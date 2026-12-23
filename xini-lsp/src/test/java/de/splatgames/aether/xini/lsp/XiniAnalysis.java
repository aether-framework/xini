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
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Owns one test analysis host with an open overlay and maximal relex verification.
 *
 * <p>Further documents may be opened as overlays, and a test loader may stand in for the disk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniAnalysis implements AutoCloseable {

    /**
     * Open host under test.
     */
    @NotNull
    private final AnalysisHost host;

    /**
     * Canonical overlay path.
     */
    @NotNull
    private final VfsPath path;

    /**
     * Opens one document in a fresh test host.
     *
     * @param uri canonical document URI
     * @param text complete initial document text
     * @param features language registration under test
     * @param loader disk stand-in, or {@code null} for the host's default loader
     * @param limits host limits
     * @throws NullPointerException if a required argument is {@code null}
     */
    private XiniAnalysis(@NotNull final String uri,
                         @NotNull final String text,
                         @NotNull final LanguageFeatures features,
                         @Nullable final FileLoader loader,
                         @NotNull final IdeLimits limits) {
        this.path = VfsPath.of(Objects.requireNonNull(uri, "uri"));
        final AnalysisHost.Builder builder = AnalysisHost.builder(Objects.requireNonNull(features, "features"))
                .limits(Objects.requireNonNull(limits, "limits"));
        this.host = (loader == null ? builder : builder.fileLoader(loader)).build();
        try {
            this.update(text, List.of());
        } catch (final RuntimeException | Error failure) {
            this.host.close();
            throw failure;
        }
    }

    /**
     * Opens one document in a fresh verified host.
     *
     * @param uri canonical document URI
     * @param text complete initial document text
     * @return owned test helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniAnalysis open(@NotNull final String uri, @NotNull final String text) {
        return new XiniAnalysis(uri, text, XiniLanguageFeatures.create(), null, verified());
    }

    /**
     * Opens one document with an explicit language registration.
     *
     * @param uri canonical document URI
     * @param text complete initial document text
     * @param features language registration under test
     * @return owned test helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniAnalysis open(@NotNull final String uri,
                                    @NotNull final String text,
                                    @NotNull final LanguageFeatures features) {
        return new XiniAnalysis(uri, text, features, null, verified());
    }

    /**
     * Opens one document in a host whose disk is the given loader.
     *
     * @param uri canonical document URI
     * @param text complete initial document text
     * @param features language registration under test
     * @param loader disk stand-in
     * @return owned test helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniAnalysis open(@NotNull final String uri,
                                    @NotNull final String text,
                                    @NotNull final LanguageFeatures features,
                                    @NotNull final FileLoader loader) {
        return new XiniAnalysis(uri, text, features, Objects.requireNonNull(loader, "loader"), verified());
    }

    /**
     * Opens one document in a host with explicit limits and the given disk.
     *
     * @param uri canonical document URI
     * @param text complete initial document text
     * @param features language registration under test
     * @param loader disk stand-in
     * @param limits host limits
     * @return owned test helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniAnalysis open(@NotNull final String uri,
                                    @NotNull final String text,
                                    @NotNull final LanguageFeatures features,
                                    @NotNull final FileLoader loader,
                                    @NotNull final IdeLimits limits) {
        return new XiniAnalysis(uri, text, features, Objects.requireNonNull(loader, "loader"), limits);
    }

    /**
     * Returns the default limits with token verification after every edit.
     *
     * @return verifying limits
     */
    @NotNull
    private static IdeLimits verified() {
        return IdeLimits.defaults().withRelexVerification(1);
    }

    /**
     * Replaces the overlay with optional sequential edit metadata.
     *
     * @param text complete replacement text
     * @param replacements sequential edits from the previous text
     * @throws NullPointerException if an argument or replacement is {@code null}
     */
    public void update(@NotNull final String text, @NotNull final List<TextReplacement> replacements) {
        this.host.apply(WorkspaceChange.builder()
                .setOverlay(this.path, Objects.requireNonNull(text, "text"),
                        List.copyOf(Objects.requireNonNull(replacements, "replacements")))
                .build());
    }

    /**
     * Opens or replaces the overlay of another document.
     *
     * @param uri canonical document URI
     * @param text complete overlay text
     * @throws NullPointerException if an argument is {@code null}
     */
    public void overlay(@NotNull final String uri, @NotNull final String text) {
        this.host.apply(WorkspaceChange.builder()
                .setOverlay(VfsPath.of(Objects.requireNonNull(uri, "uri")), Objects.requireNonNull(text, "text"),
                        List.of())
                .build());
    }

    /**
     * Closes the overlay of a document, so that its disk text counts again.
     *
     * @param uri canonical document URI
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    public void removeOverlay(@NotNull final String uri) {
        this.host.apply(WorkspaceChange.builder()
                .removeOverlay(VfsPath.of(Objects.requireNonNull(uri, "uri")))
                .build());
    }

    /**
     * Tells the host that the disk text of a document changed.
     *
     * @param uri canonical document URI
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    public void diskChanged(@NotNull final String uri) {
        this.host.apply(WorkspaceChange.builder()
                .diskChanged(VfsPath.of(Objects.requireNonNull(uri, "uri")))
                .build());
    }

    /**
     * Replaces the workspace settings, as a configuration notification of the client does.
     *
     * @param values flattened dotted settings
     * @throws NullPointerException if {@code values} or an entry is {@code null}
     */
    public void settings(@NotNull final Map<String, String> values) {
        this.host.apply(WorkspaceChange.builder()
                .settings(IdeSettings.of(Objects.requireNonNull(values, "values")))
                .build());
    }

    /**
     * Replaces the workspace folders.
     *
     * @param uris canonical folder URIs
     * @throws NullPointerException if {@code uris} or an element is {@code null}
     */
    public void folders(@NotNull final List<String> uris) {
        this.host.apply(WorkspaceChange.builder()
                .folders(Objects.requireNonNull(uris, "uris").stream().map(VfsPath::of).toList())
                .build());
    }

    /**
     * Returns the file id assigned to a path, if the host knows it.
     *
     * @param uri canonical document URI
     * @return host-local file id, or {@code null} when the host never saw the path
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @Nullable
    public FileId file(@NotNull final String uri) {
        return this.analysis().fileId(VfsPath.of(Objects.requireNonNull(uri, "uri")));
    }

    /**
     * Returns a current immutable analysis handle.
     *
     * @return current analysis snapshot
     */
    @NotNull
    public Analysis analysis() {
        return this.host.snapshot();
    }

    /**
     * Returns the file id assigned to the open path.
     *
     * @return host-local file id
     * @throws IllegalStateException if the host did not assign an id
     */
    @NotNull
    public FileId file() {
        final FileId file = this.analysis().fileId(this.path);
        if (file == null) {
            throw new IllegalStateException("open document has no file id");
        }
        return file;
    }

    /**
     * Returns the open document path.
     *
     * @return canonical path
     */
    @NotNull
    public VfsPath path() {
        return this.path;
    }

    /**
     * Closes the owned host and cancels any remaining work.
     */
    @Override
    public void close() {
        this.host.close();
    }
}
