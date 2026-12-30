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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.ModuleDirectiveView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the door of a module part that is opened in the editor on its own.
 *
 * <p>A module of several files has a door: a file named {@value #DOOR} whose header names the module with
 * {@code #module} and lists its parts with {@code #include}. A part names the same module. Read alone, a part does not
 * see the items of its siblings, so the editor reads it through its door. The door is searched beside the part and in
 * the folders above it, at most {@value #MAX_FOLDERS} of them, by trying the paths; the host lists no folder. The
 * nearest door with the part's module name decides: when it lists the part, it is the root; when it does not, the part
 * is read alone, as a stranger that merely uses the name gains nothing from it. A door lists a file with an include
 * line of its header, also one in a conditional; when the load of the door does not read the file after all, the file
 * is read alone ({@link XiniEditorLoad}).
 *
 * <p>Every file is read through the request's resolver, so the host runs the request again when the door changes.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ModuleDoors {

    /**
     * Name of the file that is the door of a module of several files.
     */
    @NotNull
    public static final String DOOR = "module.xini";

    /**
     * Largest number of folders that are searched, the part's own folder included.
     */
    static final int MAX_FOLDERS = 4;

    /**
     * A {@code #module} line at the start of a line.
     */
    @NotNull
    private static final Pattern MODULE_LINE = Pattern.compile("(?m)^[ \\t]*#module\\b");

    /**
     * An {@code #include} line at the start of a line.
     */
    @NotNull
    private static final Pattern INCLUDE_LINE = Pattern.compile("(?m)^[ \\t]*#include\\b");

    /**
     * Prevents construction of the static helper.
     */
    private ModuleDoors() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the door through which the context's document is read.
     *
     * @param context the context of the request
     * @return the path of the door that lists the document, or {@code null} when the document is no part, is a door
     *         itself, or no door of its module lists it
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static VfsPath door(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final String path = context.path().value();
        final int scheme = path.indexOf("://");
        final int slash = path.lastIndexOf('/');
        if (scheme < 0 || slash < scheme + "://".length() || DOOR.equals(path.substring(slash + 1))) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final String module = moduleName(context.text().asString(), cancellation);
        if (module == null) {
            return null;
        }
        final ResourceResolver resolver = context.resolver();
        if (!(resolver.resolve(path, null) instanceof final ResourceLookup.Found own)) {
            return null;
        }
        int end = slash;
        for (int step = 0; step < MAX_FOLDERS && end >= scheme + "://".length(); step++) {
            cancellation.checkCancelled();
            final String candidate = path.substring(0, end + 1) + DOOR;
            final String text = text(resolver, candidate, cancellation);
            if (text != null && module.equals(moduleName(text, cancellation))) {
                final ResourceId door = ((ResourceLookup.Found) resolver.resolve(candidate, null)).resource();
                return lists(resolver, door, text, own.resource(), cancellation) ? VfsPath.of(candidate) : null;
            }
            end = path.lastIndexOf('/', end - 1);
        }
        return null;
    }

    /**
     * Returns the other files of a file's module that a load read.
     *
     * <p>The files of one module see each other's items without {@code pub}. A part that the editor reads through its
     * door has all of them in its load; a file read alone has none.
     *
     * @param load a loaded load
     * @param file a file of the load
     * @return the other files that belong to the same module, in the order of the load; empty for a file that belongs
     *         to no module. A file that only uses the module's name is none of them
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<ResourceId> siblings(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        final ModuleTable table = Objects.requireNonNull(load, "load").evaluator()
                .get(XiniModelQueries.MODULE_TABLE, load.key());
        final ModuleName own = table.nameOf(file);
        if (own == null || !table.isMember(own, file)) {
            return List.of();
        }
        final List<ResourceId> siblings = new ArrayList<>();
        for (final XiniDocument document : load.graph().documents()) {
            load.cancellation().checkCancelled();
            final ResourceId resource = document.unit().resource();
            if (resource != null && !resource.equals(file) && table.isMember(own, resource)) {
                siblings.add(resource);
            }
        }
        return List.copyOf(siblings);
    }

    /**
     * Reads the module name that the header of a text gives.
     *
     * @param text the text of a file
     * @param cancellation token of the request
     * @return the name as written, or {@code null} when the header names no module
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static String moduleName(@NotNull final String text, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final Matcher line = MODULE_LINE.matcher(Objects.requireNonNull(text, "text"));
        if (!line.find()) {
            return null;
        }
        for (final SyntaxNode node : header(text, line.end(), cancellation)) {
            if (node.kind().equals(XiniKind.MODULE_DIRECTIVE.kind()) && node.parent() != null
                    && node.parent().kind().equals(XiniKind.HEADER.kind())) {
                final SyntaxToken name = new ModuleDirectiveView(node).name();
                return name == null ? null : name.text();
            }
        }
        return null;
    }

    /**
     * Reports whether a door lists a file with an include line of its header.
     *
     * @param resolver the resolver of the request
     * @param door the door's resource
     * @param text the door's text
     * @param part the file
     * @param cancellation token of the request
     * @return whether one include line of the door asks for the file
     */
    private static boolean lists(@NotNull final ResourceResolver resolver, @NotNull final ResourceId door,
                                 @NotNull final String text, @NotNull final ResourceId part,
                                 @NotNull final Cancellation cancellation) {
        final Matcher line = INCLUDE_LINE.matcher(text);
        int last = -1;
        while (line.find()) {
            last = line.end();
        }
        if (last < 0) {
            return false;
        }
        for (final String request : requests(header(text, last, cancellation))) {
            cancellation.checkCancelled();
            if (resolver.resolve(request, door) instanceof final ResourceLookup.Found found
                    && found.resource().equals(part)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the paths that the include lines of a header ask for.
     *
     * <p>The path of a line is read as {@code IncludingFiles} in the navigation package reads it, which searches the
     * files that include a document.
     *
     * @param nodes the nodes of the header
     * @return the paths in normal form, in the order of the lines
     */
    @NotNull
    private static List<String> requests(@NotNull final List<SyntaxNode> nodes) {
        final List<String> requests = new ArrayList<>();
        for (final SyntaxNode node : nodes) {
            if (!node.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind()) || !isOfHeader(node)) {
                continue;
            }
            final SyntaxToken path = new IncludeDirectiveView(node).path();
            if (path == null) {
                continue;
            }
            final String written = StringLiterals.decode(path.kind().equals(XiniKind.STRING.kind())
                    ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING, path.text()).value();
            if (written != null
                    && XiniResolvers.checkIncludePath(written) instanceof final IncludePathCheck.Accepted accepted) {
                requests.add(accepted.request());
            }
        }
        return requests;
    }

    /**
     * Tells whether a line stands in the header, directly or in a branch of a conditional of the header. A line after
     * a section is misplaced and includes nothing. Whether a branch is active is the business of the load.
     *
     * @param node the node of a line
     * @return whether only conditionals stand between the line and the header
     */
    private static boolean isOfHeader(@NotNull final SyntaxNode node) {
        SyntaxNode parent = node.parent();
        while (parent != null && (parent.kind().equals(XiniKind.CONDITIONAL_GROUP.kind())
                || parent.kind().equals(XiniKind.IF_BRANCH.kind())
                || parent.kind().equals(XiniKind.ELIF_BRANCH.kind())
                || parent.kind().equals(XiniKind.ELSE_BRANCH.kind()))) {
            parent = parent.parent();
        }
        return parent != null && parent.kind().equals(XiniKind.HEADER.kind());
    }

    /**
     * Parses the start of a text up to the end of a line.
     *
     * @param text the text
     * @param inside an offset inside the last line that is parsed
     * @param cancellation token of the request
     * @return every node of the parsed start, in document order
     */
    @NotNull
    private static List<SyntaxNode> header(@NotNull final String text, final int inside,
                                           @NotNull final Cancellation cancellation) {
        final int lineEnd = text.indexOf('\n', inside);
        final String start = lineEnd < 0 ? text : text.substring(0, lineEnd + 1);
        final List<SyntaxNode> nodes = new ArrayList<>();
        for (final SyntaxNode node : XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("header", start)),
                cancellation).tree().root().descendants()) {
            nodes.add(node);
        }
        return nodes;
    }

    /**
     * Reads a file through the resolver of the request.
     *
     * @param resolver the resolver
     * @param path the file's address
     * @param cancellation token of the request
     * @return the text, or {@code null} when the file cannot be read
     */
    @Nullable
    private static String text(@NotNull final ResourceResolver resolver, @NotNull final String path,
                               @NotNull final Cancellation cancellation) {
        return resolver.resolve(path, null) instanceof final ResourceLookup.Found found
                && resolver.load(found.resource(), cancellation) instanceof final LoadResult.Loaded loaded
                ? loaded.text().asString() : null;
    }
}
