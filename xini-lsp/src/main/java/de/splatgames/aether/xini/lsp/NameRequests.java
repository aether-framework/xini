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

import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.lsp.navigation.IncludingFiles;
import de.splatgames.aether.xini.lsp.navigation.NameUses;
import de.splatgames.aether.xini.lsp.navigation.XiniReferences;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Answers where a name is and which files its rename would change, in a form for the plugin of an editor.
 *
 * <p>The answers agree with those to {@code textDocument/references} and {@code textDocument/rename}, but hold plain
 * places and addresses only, so a plugin can ask without the types of its editor's protocol library. Nothing is
 * changed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameRequests {

    /**
     * Protocol method that answers with the places of a name.
     */
    @NotNull
    static final String USES = "xini/uses";

    /**
     * Protocol method that answers with the files that a rename would change.
     */
    @NotNull
    static final String RENAME_FILES = "xini/renameFiles";

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private NameRequests() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the uses and the declaration of a name.
     *
     * <p>A limit and a file that cannot be read are no failure: the answer then holds what was found and tells the
     * user why something may be missing.
     *
     * <p>Every closed file that the server has read is compared with the disk. A file without a place in the answer
     * can have one by now, and the answer would call itself complete.
     *
     * @param params the place of the name
     * @param context the context of the request
     * @param read the files that the server has read
     * @return the places by address and position, none when no name is there, or {@code null} for a document that is
     *         unknown
     * @throws RpcException if a closed file has another text on the disk by now; the next request reads it again
     */
    @Blocking
    @Nullable
    static NameUsesCodec.Answer uses(@NotNull final LspTextDocumentPositionParams params,
                                     @NotNull final LspRequestContext context, @NotNull final ReadFiles read) {
        final FilePosition caret = caret(params.textDocument(), params.position(), context);
        final NameUses uses = caret == null ? null
                : context.inFile(caret.file(), features -> XiniReferences.uses(features, caret.offset()));
        if (uses == null) {
            return null;
        }
        final Map<FileId, PositionConverter> converters = new HashMap<>();
        final List<NameUses.Place> found = new ArrayList<>(uses.places());
        found.sort(Comparator.comparing((@NotNull final NameUses.Place place) ->
                        context.uriOf(place.range().file()))
                .thenComparingInt(place -> place.range().range().start())
                .thenComparingInt(place -> place.range().range().end()));
        final List<NameUsesCodec.Place> places = new ArrayList<>();
        for (final NameUses.Place place : found) {
            final FileRange range = place.range();
            final PositionConverter positions = converters.computeIfAbsent(range.file(), file ->
                    Objects.requireNonNull(context.positions(file), "a file that was read has a text"));
            places.add(new NameUsesCodec.Place(context.uriOf(range.file()), positions.toRange(range.range()),
                    place.inactive()));
        }
        requireCurrent(converters.keySet(), caret.file(), read, context);
        return new NameUsesCodec.Answer(places, uses.reason());
    }

    /**
     * Finds the files that a rename would change.
     *
     * <p>Every closed file that the server has read is compared with the disk, as for the rename itself, also when the
     * rename is refused. A file without a use in the server's text can have one by now.
     *
     * @param params the place of the name and the new name
     * @param context the context of the request
     * @param read the files that the server has read
     * @return the addresses of the files, or {@code null} for a document that is unknown and for a rename that is
     *         refused
     * @throws RpcException if a closed file has another text on the disk by now; the next request reads it again
     */
    @Blocking
    @Nullable
    @Unmodifiable
    static List<String> renameFiles(@NotNull final LspRenameParams params, @NotNull final LspRequestContext context,
                                    @NotNull final ReadFiles read) {
        final FilePosition caret = caret(params.textDocument(), params.position(), context);
        if (caret == null) {
            return null;
        }
        final RenameResult result =
                context.analysis().rename(caret, params.newName(), context.cancellation());
        requireCurrent(result instanceof final RenameResult.Edits edits ? edits.edit().files() : Set.of(),
                caret.file(), read, context);
        return !(result instanceof final RenameResult.Edits edits) ? null
                : edits.edit().files().stream().map(context::uriOf).toList();
    }

    /**
     * Ends a request whose answer rests on an old text of a closed file.
     *
     * <p>An editor that does not watch files never reports such a change, and the places of the answer would point at
     * other characters. The server forgets the old texts here, so the same request succeeds when it is sent again.
     *
     * <p>Of the files that the server has read, only those count that include lines link to the requesting document or
     * to a file of the answer. A change to any other file cannot change the answer, and the server never forgets a path
     * that it has read.
     *
     * @param files the files of the answer; they count on their own, because an embedding program can replace the
     *              loader that remembers the files
     * @param document the file of the request
     * @param read the files that the server has read
     * @param context the context of the request, outside the action of {@link LspRequestContext#inFile}
     * @throws RpcException if a closed file has another text on the disk, or a linked text cannot be loaded
     */
    @Blocking
    static void requireCurrent(@NotNull final Collection<FileId> files, @NotNull final FileId document,
                               @NotNull final ReadFiles read, @NotNull final LspRequestContext context) {
        final Analysis analysis = context.analysis();
        final Set<VfsPath> seeds = new LinkedHashSet<>();
        seeds.add(analysis.path(document));
        files.forEach(file -> seeds.add(analysis.path(file)));
        final List<FileId> known = new ArrayList<>(read.in(analysis));
        known.addAll(analysis.openFiles());
        final Set<VfsPath> paths = new LinkedHashSet<>();
        known.forEach(file -> paths.add(analysis.path(file)));
        final Set<VfsPath> unreadable = new LinkedHashSet<>();
        final Set<VfsPath> connected = IncludingFiles.shared().connected(seeds, paths, held(path -> {
            final FileId file = analysis.fileId(path);
            return file == null ? null : analysis.text(file, context.cancellation());
        }, unreadable), context.cancellation());
        if (!Collections.disjoint(connected, unreadable)) {
            throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
        }
        final Set<FileId> compared = new LinkedHashSet<>(files);
        for (final FileId file : read.in(analysis)) {
            if (connected.contains(analysis.path(file))) {
                compared.add(file);
            }
        }
        if (!context.changedOnDisk(compared).isEmpty()) {
            throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
        }
    }

    /**
     * Wraps a source of texts.
     *
     * @param source gives the text of a file
     * @param unreadable receives the files whose text cannot be loaded
     * @return the source, which answers {@code null} for those files
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Function<VfsPath, SourceText> held(@NotNull final Function<? super VfsPath, SourceText> source,
                                              @NotNull final Set<VfsPath> unreadable) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(unreadable, "unreadable");
        return path -> {
            try {
                return source.apply(path);
            } catch (final QueryException _) {
                unreadable.add(path);
                return null;
            }
        };
    }

    /**
     * Returns a place of a request as a place of the analysis.
     *
     * @param document the document
     * @param position the position in it
     * @param context the context of the request
     * @return the place, or {@code null} for a document that is unknown
     */
    @Nullable
    private static FilePosition caret(@NotNull final LspTextDocumentIdentifier document,
                                      @NotNull final LspPosition position, @NotNull final LspRequestContext context) {
        final FileId file = context.fileOf(document.uri());
        final PositionConverter positions = file == null ? null : context.positions(file);
        return positions == null ? null : new FilePosition(file, positions.toOffset(position));
    }
}
