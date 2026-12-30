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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.navigation.IncludingFiles;
import de.splatgames.aether.xini.lsp.navigation.KeyOverrides;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Answers which keys of a document override another occurrence and which are overridden, in all files of the workspace.
 *
 * <p>The keys of the document and of its includes are always answered. The files that include the document are searched
 * and loaded for {@link #BUDGET} at most; when that is over, the answer has what was found and says that it is not
 * complete. The next request gets further, because the server remembers what it read.
 *
 * <p>The answer holds names of keys and places, never a value or a type.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. Requests at the same time do not wait for one another.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeyOverridesRequest {

    /**
     * Protocol method of the request.
     */
    @NotNull
    static final String METHOD = "xini/keyOverrides";

    /**
     * Member of {@code experimental} in the server capabilities that announces the request.
     */
    @NotNull
    static final String CAPABILITY = "xiniKeyOverrides";

    /**
     * Time for the files that include the document.
     */
    @NotNull
    private static final Duration BUDGET = Duration.ofSeconds(3);

    /**
     * Places in one answer after which the remaining keys are left out, so that a message stays small.
     */
    private static final int MAX_PLACES = 10_000;

    /**
     * The search for including files, which remembers what it read and is shared with the other requests.
     */
    @NotNull
    private final IncludingFiles files = IncludingFiles.shared();

    /**
     * Starts the time of one request and tells from then on whether it is over.
     */
    @NotNull
    private final Supplier<BooleanSupplier> budgets;

    /**
     * Creates the request for one server.
     */
    KeyOverridesRequest() {
        this(() -> {
            final long start = System.nanoTime();
            return () -> System.nanoTime() - start > BUDGET.toNanos();
        });
    }

    /**
     * Creates the request with another measure of time.
     *
     * @param budgets starts the time of one request and tells from then on whether it is over
     * @throws NullPointerException if {@code budgets} is {@code null}
     */
    KeyOverridesRequest(@NotNull final Supplier<BooleanSupplier> budgets) {
        this.budgets = Objects.requireNonNull(budgets, "budgets");
    }

    /**
     * Returns the search that finds the including files.
     *
     * @return the search
     */
    @NotNull
    IncludingFiles files() {
        return this.files;
    }

    /**
     * Answers one request.
     *
     * @param document the document asked about
     * @param context the context of the request
     * @param read the files that the server has read
     * @return the relations; none for an unknown address and for a text of the library
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled or a document changes
     * @throws de.splatgames.aether.nodes.json.rpc.RpcException if the address is malformed, or if a closed file
     *                                                          that the server has read has another text on
     *                                                          the disk by now; the next request reads it
     *                                                          again
     */
    @Blocking
    @NotNull
    KeyOverridesCodec.Answer answer(@NotNull final LspTextDocumentIdentifier document,
                                    @NotNull final LspRequestContext context, @NotNull final ReadFiles read) {
        final VfsPath path = path(document.uri());
        // fileOf refuses a malformed address as an invalid parameter, as every other request does
        final FileId file = path != null && LibraryDocuments.isLibrary(path) ? null : context.fileOf(document.uri());
        if (path == null || file == null) {
            return KeyOverridesCodec.Answer.EMPTY;
        }
        final BooleanSupplier spent = this.budgets.get();
        final IncludingFiles.Found found = this.files.find(path, open(context), folders(context),
                context.cancellation(), spent);
        final KeyOverrides relations = context.inFile(file,
                features -> KeyOverrides.of(features, found.roots(), found.complete(), spent));
        return relations == null ? KeyOverridesCodec.Answer.EMPTY : answer(relations, file, context, read);
    }

    /**
     * Reads an address of a client.
     *
     * @param uri the address
     * @return its path, or {@code null} when it is malformed
     */
    @Nullable
    private static VfsPath path(@NotNull final String uri) {
        try {
            return DocumentUris.toPath(uri);
        } catch (final IllegalArgumentException malformed) {
            return null;
        }
    }

    /**
     * Returns the open documents with their unsaved texts.
     *
     * @param context the context of the request
     * @return the open documents
     */
    @NotNull
    @Unmodifiable
    private static List<IncludingFiles.Open> open(@NotNull final LspRequestContext context) {
        final Analysis analysis = context.analysis();
        final List<IncludingFiles.Open> open = new ArrayList<>();
        for (final FileId file : analysis.openFiles()) {
            final SourceText text = analysis.text(file, context.cancellation());
            if (text != null) {
                open.add(new IncludingFiles.Open(analysis.path(file), text));
            }
        }
        return List.copyOf(open);
    }

    /**
     * Returns the workspace folders on this machine.
     *
     * @param context the context of the request
     * @return the folders, without addresses that name no local folder
     */
    @NotNull
    @Unmodifiable
    private static List<Path> folders(@NotNull final LspRequestContext context) {
        final List<Path> folders = new ArrayList<>();
        for (final String root : context.workspaceRoots()) {
            final VfsPath path = path(root);
            final Path folder = path == null ? null : path.resource().toPath();
            if (folder != null) {
                folders.add(folder);
            }
        }
        return List.copyOf(folders);
    }

    /**
     * Converts an answer.
     *
     * @param relations the relations of the document
     * @param file the document
     * @param context the context of the request
     * @param read the files that the server has read
     * @return their protocol form
     * @throws de.splatgames.aether.nodes.json.rpc.RpcException if a closed file has another text on the disk by now
     */
    @NotNull
    private static KeyOverridesCodec.Answer answer(@NotNull final KeyOverrides relations, @NotNull final FileId file,
                                                   @NotNull final LspRequestContext context,
                                                   @NotNull final ReadFiles read) {
        final Places converter = new Places(context);
        final List<KeyOverridesCodec.Key> keys = new ArrayList<>();
        boolean complete = relations.complete();
        int places = 0;
        for (final KeyOverrides.Key key : relations.keys()) {
            context.cancellation().checkCancelled();
            places += key.overrides().size() + key.overriddenBy().size();
            if (places > MAX_PLACES) {
                complete = false;
                break;
            }
            keys.add(new KeyOverridesCodec.Key(key.name(), converter.location(key.range()).range(),
                    key.overrides().stream().map(converter::location).toList(),
                    key.overriddenBy().stream().map(converter::location).toList()));
        }
        NameRequests.requireCurrent(converter.files(), file, read, context);
        return new KeyOverridesCodec.Answer(complete, keys);
    }
}
