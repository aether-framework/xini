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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.navigation.XiniHover;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes the texts of the standard library and what the language server knows about them into a directory.
 *
 * <p>An editor that shows the library without a running server packs the result. The directory receives:
 *
 * <ul>
 *   <li>{@code xini-library/<path>.xini}: the text with the address {@code xini:<path>};
 *   <li>{@code xini-library/modules.txt}: one line for every module with its name, its version, and its file or
 *       directory below {@code xini-library}, separated by tabs;
 *   <li>{@code xini-library-index/<path>.txt}: the tokens, links, descriptions and folding ranges of the text.
 * </ul>
 *
 * <p>An index file has one record on every line, with fields separated by tabs. Offsets count UTF-16 units and an end
 * is exclusive.
 *
 * <pre>{@code
 * xini-library-index 2 <length> <hash>     first line; String.hashCode of the text
 * d <id> <page>                            a description as JSON on one line, see DocPageJson
 * t <start> <end> <type> <modifier,...>    a token with the names of the server's legend, - without a modifier
 * l <start> <end> <address> <start> <end>  a name and the name of its declaration
 * h <start> <end> <id>                     a name and its description, which stands above
 * f <start> <end>                          a folding range
 * }</pre>
 *
 * <p>A run first removes the two directories it writes, so that a file of an earlier export, such as one of a text
 * that the library no longer has, does not stay. Nothing else in the directory is touched.
 *
 * <p>The records {@code t}, {@code l} and {@code h} are ascending and disjoint. The files are UTF-8 with the line end
 * {@code \n}, and two runs write the same bytes.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class LibraryExport {

    /**
     * Directory of the texts.
     */
    @NotNull
    private static final String TEXTS = "xini-library";

    /**
     * Directory of the index files.
     */
    @NotNull
    private static final String INDEX = "xini-library-index";

    /**
     * Length of the scheme of an address, {@code xini:}.
     */
    private static final int SCHEME = "xini:".length();

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private LibraryExport() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes the library.
     *
     * @param arguments the directory, which is created when it is missing
     * @throws IllegalArgumentException if there is not exactly one argument
     * @throws IOException if a file cannot be written
     */
    public static void main(@NotNull final String[] arguments) throws IOException {
        if (arguments.length != 1) {
            throw new IllegalArgumentException("expected one argument, the output directory");
        }
        write(Path.of(arguments[0]), LibraryTexts.parts());
    }

    /**
     * Writes texts and their index files.
     *
     * @param directory the output directory
     * @param parts the texts, each with the address that the library knows
     * @throws IllegalStateException if a text has a carriage return, which editors drop and so shift every offset
     * @throws IOException if a file cannot be written
     */
    static void write(@NotNull final Path directory, @NotNull final List<LibraryPart> parts) throws IOException {
        final Map<String, String> modules = new HashMap<>();
        try (AnalysisHost host = AnalysisHost.builder(XiniLanguageFeatures.create())
                .fileLoader(LibraryDocuments.over((@NotNull final VfsPath _, @NotNull final Cancellation _) -> null))
                .build()) {
            final WorkspaceChange.Builder change = WorkspaceChange.builder();
            for (final LibraryPart part : parts) {
                if (part.text().indexOf('\r') >= 0) {
                    throw new IllegalStateException("carriage return in " + part.resource().canonical());
                }
                change.setOverlay(VfsPath.of(part.resource().canonical()), part.text(), List.of());
            }
            host.apply(change.build());
            final Analysis analysis = host.snapshot();
            clear(directory.resolve(TEXTS));
            clear(directory.resolve(INDEX));
            for (final LibraryPart part : parts) {
                final String path = part.resource().canonical().substring(SCHEME);
                save(directory.resolve(TEXTS).resolve(path + ".xini"), part.text());
                save(directory.resolve(INDEX).resolve(path + ".txt"), index(analysis, part));
                final int folder = path.indexOf('/');
                modules.put(folder < 0 ? path : path.substring(0, folder), folder < 0 ? path + ".xini"
                        : path.substring(0, folder));
            }
        }
        save(directory.resolve(TEXTS).resolve("modules.txt"), modules.entrySet().stream()
                .sorted(Map.Entry.<String, String>comparingByKey(
                        Comparator.comparing((@NotNull final String name) -> !name.equals("prelude"))
                                .thenComparing(Comparator.naturalOrder())))
                .map(module -> "xini:" + module.getKey() + '\t' + XiniServer.SERVER_VERSION + '\t'
                        + module.getValue() + '\n')
                .collect(Collectors.joining()));
    }

    /**
     * Removes a directory of an earlier export with everything in it, so that a file of a text that the library no
     * longer has does not stay behind. Only the two directories of the export are cleared, never their parent.
     *
     * @param folder one of the two directories
     * @throws IOException if a file cannot be removed
     */
    private static void clear(@NotNull final Path folder) throws IOException {
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(folder)) {
            for (final Path each : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(each);
            }
        }
    }

    /**
     * Writes one file.
     *
     * @param file the file
     * @param text its content
     * @throws IOException if it cannot be written
     */
    private static void save(@NotNull final Path file, @NotNull final String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    /**
     * Builds the index of one text.
     *
     * @param analysis snapshot in which every text is open
     * @param part the text
     * @return the content of the index file
     */
    @NotNull
    private static String index(@NotNull final Analysis analysis, @NotNull final LibraryPart part) {
        final FileId file = analysis.fileId(VfsPath.of(part.resource().canonical()));
        final StringBuilder tokens = new StringBuilder();
        final StringBuilder links = new StringBuilder();
        final StringBuilder hovers = new StringBuilder();
        final Map<String, Integer> descriptions = new HashMap<>();
        for (final HighlightToken token : analysis.highlights(file, null, Cancellation.NONE)) {
            final String modifiers = HighlightModifier.standard().stream().filter(token::has)
                    .map(HighlightModifier::name).collect(Collectors.joining(","));
            line(tokens, "t", token.start(), token.end(), token.kind().name(),
                    modifiers.isEmpty() ? "-" : modifiers);
            if (!token.has(HighlightModifier.DEFAULT_LIBRARY)) {
                continue;
            }
            final FilePosition position = new FilePosition(file, token.start());
            for (final NavigationTarget target : analysis.definition(position, Cancellation.NONE)) {
                line(links, "l", token.start(), token.end(), analysis.path(target.file()).value(),
                        target.focusRange().start(), target.focusRange().end());
            }
            final XiniHover.Page hover = analysis.inFile(file, Cancellation.NONE,
                    features -> XiniHover.page(features, token.start()));
            if (hover != null) {
                final String page = Json.write(hover.json(null, place -> location(analysis, place)));
                Integer id = descriptions.get(page);
                if (id == null) {
                    id = descriptions.size();
                    descriptions.put(page, id);
                    line(hovers, "d", id, page);
                }
                line(hovers, "h", hover.range().start(), hover.range().end(), id);
            }
        }
        final StringBuilder result = new StringBuilder();
        line(result, "xini-library-index", 2, part.text().length(), part.text().hashCode());
        result.append(tokens).append(links).append(hovers);
        for (final FoldingRange range : analysis.folding(file, Cancellation.NONE)) {
            line(result, "f", range.start(), range.end());
        }
        return result.toString();
    }

    /**
     * Appends one record.
     *
     * @param target the records so far
     * @param fields the fields, none with a tab or a line end
     */
    private static void line(@NotNull final StringBuilder target, @NotNull final Object... fields) {
        for (int index = 0; index < fields.length; index++) {
            target.append(index == 0 ? "" : "\t").append(fields[index]);
        }
        target.append('\n');
    }

    /**
     * Returns the address and the lines of a place in the library.
     *
     * @param analysis snapshot in which every text is open
     * @param place the place
     * @return the location
     */
    @NotNull
    private static LspLocation location(@NotNull final Analysis analysis, @NotNull final FileRange place) {
        final SourceText text = Objects.requireNonNull(analysis.text(place.file(), Cancellation.NONE),
                "every text is open");
        return new LspLocation(analysis.path(place.file()).value(), PositionConverter.of(text).toRange(place.range()));
    }
}
