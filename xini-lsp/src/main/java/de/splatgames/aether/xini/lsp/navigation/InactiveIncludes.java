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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Follows the include lines in branches that are not active, for one rename.
 *
 * <p>A load does not read the files behind such a line, but with other symbols it would, and then they stand beside the
 * files that are read now. The line is in the way when a file behind it uses the name and nobody can say what it means
 * there, or when the files on both sides of the line name two different things by it: modules of the same name can take
 * each other's place. A file that names the renamed target itself is changed like every other one, because it includes
 * the declaring file and is found by that.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class InactiveIncludes {

    /**
     * Largest number of files that are opened behind such lines.
     */
    static final int MAX_FILES = 256;

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * The renamed target.
     */
    @NotNull
    private final NameTarget target;

    /**
     * The normalized name that the target has.
     */
    @NotNull
    private final String name;

    /**
     * The name of the module that declares the target, or {@code null} when it has none.
     */
    @Nullable
    private final String module;

    /**
     * Tells whether the time for the search is over.
     */
    @NotNull
    private final BooleanSupplier spent;

    /**
     * What was found behind each file that was opened.
     */
    @NotNull
    private final Map<VfsPath, Behind> known = new HashMap<>();

    /**
     * Creates a search that has opened nothing yet.
     *
     * @param context the context of the request
     * @param target the renamed target
     * @param name the normalized name that the target has
     * @param module the name of the module that declares the target, or {@code null} when it has none
     * @param spent tells whether the time for the search is over
     */
    InactiveIncludes(@NotNull final FeatureContext context, @NotNull final NameTarget target,
                     @NotNull final String name, @Nullable final String module, @NotNull final BooleanSupplier spent) {
        this.context = context;
        this.target = target;
        this.name = name;
        this.module = module;
        this.spent = spent;
    }

    /**
     * Reports whether the search opened as many files as it may.
     *
     * @return whether it did
     */
    boolean isFull() {
        return this.known.size() == MAX_FILES;
    }

    /**
     * Finds the include lines of a load that are not active and lead to a use of the name that is in the way.
     *
     * @param load the load
     * @param found receives the lines
     * @return whether every file behind the lines could be searched in time
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean collect(@NotNull final NavigationLoad load, @NotNull final List<NameObstacle> found) {
        final Set<ResourceId> read = Set.copyOf(load.files());
        final List<Line> lines = lines(load);
        final boolean rival = !lines.isEmpty()
                && !NameScan.uses(load, this.target, this.name, this.module).others().isEmpty();
        for (final Line line : lines) {
            final Set<VfsPath> asked = new HashSet<>();
            final ArrayDeque<VfsPath> waiting = new ArrayDeque<>(List.of(line.target()));
            while (!waiting.isEmpty()) {
                final VfsPath file = waiting.remove();
                // a file that the load reads anyway is searched with it, and so are the inactive lines of that file
                if (read.contains(file.resource()) || !asked.add(file)) {
                    continue;
                }
                Behind behind = this.known.get(file);
                if (behind == null) {
                    if (this.known.size() == MAX_FILES || this.spent.getAsBoolean()) {
                        return false;
                    }
                    behind = this.open(file);
                    this.known.put(file, behind);
                }
                if (!read.containsAll(behind.uses().others()) || rival && !read.containsAll(behind.uses().own())) {
                    found.add(new NameObstacle(line.file(), line.path().range(), load.load().locate(line.path()),
                            "`" + this.name + "` also stands in the file that is included here, and this branch is not "
                                    + "active, so its meaning is not known.", true));
                    break;
                }
                waiting.addAll(behind.further());
            }
        }
        return true;
    }

    /**
     * Opens a file as the root of a load of its own, which reads what the file includes.
     *
     * @param file the file
     * @return what stands in the files of the load
     */
    @NotNull
    private Behind open(@NotNull final VfsPath file) {
        this.context.cancellation().checkCancelled();
        try (NavigationLoad load = NavigationLoad.openOther(this.context, file)) {
            if (load == null) {
                final Path path = file.resource().toPath();
                // nothing can include a file that is not there; one that is there and cannot be read may hold the name
                return new Behind(new NameScan.Uses(Set.of(), path == null
                        || !Files.exists(path, LinkOption.NOFOLLOW_LINKS) ? Set.of() : Set.of(file.resource())),
                        Set.of());
            }
            return new Behind(NameScan.uses(load, this.target, this.name, this.module), targets(load));
        }
    }

    /**
     * Lists the files that a load would read with other symbols.
     *
     * @param load the load
     * @return the files that its include lines in branches that are not active name
     */
    @NotNull
    @Unmodifiable
    static Set<VfsPath> targets(@NotNull final NavigationLoad load) {
        final Set<VfsPath> targets = new LinkedHashSet<>();
        for (final Line line : lines(load)) {
            targets.add(line.target());
        }
        return Collections.unmodifiableSet(targets);
    }

    /**
     * Lists the include lines of a load that are not active.
     *
     * @param load the load
     * @return the lines that name a file, in graph order
     */
    @NotNull
    @Unmodifiable
    private static List<Line> lines(@NotNull final NavigationLoad load) {
        final List<Line> lines = new ArrayList<>();
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource == null) {
                continue;
            }
            load.cancellation().checkCancelled();
            final ActiveItems items = load.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                    new FileKey(load.load().key(), resource));
            if (items.inactiveRanges().isEmpty()) {
                continue;
            }
            for (final SyntaxNode node : document.syntax().root().descendants()) {
                if (!node.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind()) || items.isActive(node.range().start())) {
                    continue;
                }
                final IncludeDirectiveView include = new IncludeDirectiveView(node);
                final SyntaxToken path = include.path();
                final VfsPath target = IncludingFiles.target(resource, include);
                if (path != null && target != null) {
                    final TextRange range = path.range();
                    lines.add(new Line(resource, Span.of(document.unit().id(), range), target));
                }
            }
        }
        return List.copyOf(lines);
    }

    /**
     * An include line that is not active.
     *
     * @param file the file that holds the line
     * @param path the written path
     * @param target the named file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Line(@NotNull ResourceId file, @NotNull Span path, @NotNull VfsPath target) {
    }

    /**
     * What stands behind an include line.
     *
     * @param uses the files that use the name
     * @param further the files that these files include in branches that are not active either
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Behind(@NotNull NameScan.Uses uses, @NotNull @Unmodifiable Set<VfsPath> further) {
    }
}
