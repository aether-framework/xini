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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeInputs;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.model.secret.SecretSummaries;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An open document that holds a text of the standard library.
 *
 * <p>There are two kinds. A document with an {@code xini:} address is a text as the library ships it. A {@code .xini}
 * file below a folder with a file named {@value #MARKER} is a source file of the library, which somebody works on. Both
 * are read by the rules of library files. Any other file that uses those forms or claims a module of the library stays
 * an ordinary file with its errors, because loading it fails.
 *
 * <p>A file below the marker is a source file of the library only when its header names a module of the namespace
 * {@code xini} and its text has the word {@code secret} nowhere outside of comments and strings (see
 * {@link #isSource(String)}). The library has no secrets, so every other file below the marker, a file that has one
 * included, is an ordinary file in every respect: its diagnostics, hovers, outline, tokens, definitions and folds
 * are those of any file, and every one of them keeps the protection of secret values.
 *
 * <p>The marker means something to the editor only. It is looked up through the file loader of the host, so its answer
 * belongs to the revision of the request and is kept by the host.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDocuments
 */
@ApiStatus.Internal
public final class LibraryDocument {

    /**
     * Name of the file that marks the root folder of the library's sources.
     */
    public static final String MARKER = ".xini-library";

    /**
     * Folder below the root that holds the modules of a single file. It is no part of their addresses.
     */
    @NotNull
    public static final String SINGLE_FILE_MODULES = "capability/";

    /**
     * Ending of a source file.
     */
    @NotNull
    public static final String EXTENSION = ".xini";

    /**
     * Largest number of folders above a file that are searched for the marker.
     */
    private static final int MAX_FOLDERS = 64;

    /**
     * Diagnostics between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * The trees of one host. The query reads nothing, so its result lives as long as the host's engine.
     */
    @NotNull
    private static final QueryDef<String, Parses> OF_HOST =
            QueryDef.<String, Parses>builder("xini.lsp.library", (_, _) -> new Parses()).noBackdate().build();

    /**
     * The unit that the ranges of the tree count in.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Root folder of the source tree with its final slash, or {@code null} for a text at its library address.
     */
    @Nullable
    private final String folder;

    /**
     * Address of the text in the library.
     */
    @NotNull
    private final ResourceId source;

    /**
     * Syntax tree of the text.
     */
    @NotNull
    private final SyntaxNode root;

    /**
     * Keeps what is known about one document.
     *
     * @param unit the unit that the ranges of the tree count in
     * @param folder root folder of the source tree, or {@code null}
     * @param source address in the library
     * @param root root of the syntax tree
     */
    private LibraryDocument(@NotNull final SourceUnit unit, @Nullable final String folder,
                            @NotNull final ResourceId source, @NotNull final SyntaxNode root) {
        this.unit = unit;
        this.folder = folder;
        this.source = source;
        this.root = root;
    }

    /**
     * Reads the document of a request when it holds a text of the library.
     *
     * @param context context of the request
     * @return the document, or {@code null} for every ordinary file
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static LibraryDocument of(@NotNull final FeatureContext context) {
        final VfsPath path = Objects.requireNonNull(context, "context").path();
        if (LibraryDocuments.isLibrary(path)) {
            return new LibraryDocument(context.unit(), null, path.resource(), context.syntax().tree().root());
        }
        final String folder = folder(context);
        return folder == null ? null : new LibraryDocument(context.unit(), folder, address(path.value(), folder),
                parse(context).tree().root());
    }

    /**
     * Returns whether the document of a request holds a text of the library.
     *
     * @param context context of the request
     * @return whether {@link #of(FeatureContext)} has an answer
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static boolean isLibrary(@NotNull final FeatureContext context) {
        return LibraryDocuments.isLibrary(context.path()) || folder(context) != null;
    }

    /**
     * Collects what is wrong in a source file of the library: what the parser of library files finds and what
     * {@code LibrarySourceCheck} finds in its declarations.
     *
     * <p>A text at its library address has no diagnostics, because nobody can repair it there. A source file has no
     * secret by the rule of {@link #isSource(String)}; the messages are still reduced to their summary form when the
     * tree holds one, so that a defect of that rule cannot show the text of a secret.
     *
     * @param context context of the request
     * @return the diagnostics, empty for a text at its library address, or {@code null} when the document holds no
     *         text of the library, so that the checks of ordinary files apply
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static List<Diagnostic> diagnostics(@NotNull final FeatureContext context) {
        if (LibraryDocuments.isLibrary(Objects.requireNonNull(context, "context").path())) {
            return List.of();
        }
        final String folder = folder(context);
        if (folder == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final XiniParse parse = parse(context);
        final boolean secret = !SecretSyntax.valueRanges(parse.tree().root(), cancellation).isEmpty();
        final Set<Integer> secrets = SecretKeyMasking.ambiguousSecretKeys(parse.tree().root(), cancellation);
        final List<Diagnostic> found = new ArrayList<>();
        int count = 0;
        for (final Diagnostic diagnostic : parse.diagnostics()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            found.add(SecretKeyMasking.mask(diagnostic, secrets));
        }
        if (!secret) {
            found.addAll(LibrarySourceCheck.check(context, new LibraryDocument(context.unit(), folder,
                    address(context.path().value(), folder), parse.tree().root())));
        }
        return secret ? found.stream().map(LibraryDocument::summary).toList() : found;
    }

    /**
     * Returns whether a text is a source file of the standard library.
     *
     * <p>The header of the file names a module of the namespace {@code xini} with {@code #module}, and the word
     * {@code secret}, in any case, occurs in no token outside comments and strings. The test reads the tokens of the
     * lexer, so that it agrees with the lexer on where a comment ends, whatever the line end is; a doubt makes the
     * file an ordinary one.
     *
     * @param text the text of the file
     * @return whether the file is read by the rules of library files
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static boolean isSource(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SyntaxNode root = XiniLanguage.library()
                .parse(SourceUnit.standalone(SourceText.of("library source", text)), Cancellation.NONE).tree().root();
        boolean module = false;
        final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.MODULE_DIRECTIVE && node.parent() != null
                    && XiniKind.of(node.parent().kind()) == XiniKind.HEADER
                    && moduleName(node.text().strip()) != null) {
                module = true;
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child) {
                    pending.push(child);
                } else if (element instanceof SyntaxToken token && !isQuiet(token)
                        && token.text().toLowerCase(Locale.ROOT).contains("secret")) {
                    return false;
                }
            }
        }
        return module;
    }

    /**
     * Returns whether a token is a comment or a string, which the word {@code secret} may appear in.
     *
     * @param token the token
     * @return whether the token is trivia, a comment or a string literal
     */
    private static boolean isQuiet(@NotNull final SyntaxToken token) {
        if (token.kind().isTrivia()) {
            return true;
        }
        final XiniKind kind = XiniKind.of(token.kind());
        return kind == XiniKind.DOC_COMMENT || kind == XiniKind.STRING || kind == XiniKind.RAW_STRING
                || kind == XiniKind.TEXT_BLOCK || kind == XiniKind.RAW_TEXT_BLOCK;
    }

    /**
     * Reads the name that a {@code #module} line gives.
     *
     * @param line a line of the header, stripped
     * @return the module name that starts with {@code xini}, or {@code null} for any other line
     */
    @Nullable
    static String moduleName(@NotNull final String line) {
        if (!line.startsWith("#module")) {
            return null;
        }
        final String rest = line.substring("#module".length());
        if (rest.isEmpty() || !Character.isWhitespace(rest.charAt(0))) {
            return null;
        }
        final String name = rest.strip().split("[\\s/]", 2)[0];
        return name.equals("xini") || name.startsWith("xini.") ? name : null;
    }

    /**
     * Reduces a diagnostic to its summary form, which holds no text of the source.
     *
     * @param diagnostic the diagnostic
     * @return the diagnostic with its labels and its code, and a fixed message
     */
    @NotNull
    private static Diagnostic summary(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = diagnostic.code();
        if (code != null) {
            return SecretSummaries.summary(diagnostic, code);
        }
        final Diagnostic.Builder builder = Diagnostic.builder(diagnostic.severity(), Message.text("internal error"));
        for (final Label label : diagnostic.labels()) {
            Objects.requireNonNull(builder.label(new Label(label.span(), null, label.style())), "summary builder");
        }
        return builder.build();
    }

    /**
     * Lists the source files of the library tree that are known to the request: the shipped parts that the tree
     * has, and every open document below the root folder that is a source file.
     *
     * <p>The host does not list directories, so a file of the tree that is neither a shipped part nor open is not
     * known. A text that is no source file of the library by {@link #isSource(String)} is left out.
     *
     * @param context context of the request
     * @param folder root folder of the tree with its final slash
     * @return the files, the shipped parts first in their order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<TreeFile> treeFiles(@NotNull final FeatureContext context, @NotNull final String folder) {
        Objects.requireNonNull(folder, "folder");
        final Cancellation cancellation = Objects.requireNonNull(context, "context").cancellation();
        final List<TreeFile> files = new ArrayList<>();
        final Set<ResourceId> seen = new HashSet<>();
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String address = part.resource().canonical();
            final String name = address.substring(address.indexOf(':') + 1);
            final ResourceId file = ResourceId.parse(folder + (name.indexOf('/') < 0 ? SINGLE_FILE_MODULES : "")
                    + name + EXTENSION);
            if (context.resolver().load(file, cancellation) instanceof final LoadResult.Loaded loaded
                    && isSource(loaded.text().asString()) && seen.add(file)) {
                files.add(new TreeFile(file, part.resource(), loaded.text()));
            }
        }
        final Analysis analysis = context.analysis();
        for (final FileId open : analysis.openFiles()) {
            cancellation.checkCancelled();
            final VfsPath path = analysis.path(open);
            if (!path.value().startsWith(folder) || !path.value().endsWith(EXTENSION)
                    || !seen.add(path.resource())) {
                continue;
            }
            if (context.resolver().load(path.resource(), cancellation) instanceof final LoadResult.Loaded loaded
                    && isSource(loaded.text().asString())) {
                files.add(new TreeFile(path.resource(), address(path.value(), folder), loaded.text()));
            }
        }
        return files;
    }

    /**
     * One source file of the library tree.
     *
     * @param resource address of the file
     * @param source address of the text in the library
     * @param text the current text of the file, unsaved changes included
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record TreeFile(@NotNull ResourceId resource, @NotNull ResourceId source, @NotNull SourceText text) {
    }

    /**
     * Returns the syntax tree of the text by the rules of library files.
     *
     * @return the root of the tree
     */
    @NotNull
    public SyntaxNode root() {
        return this.root;
    }

    /**
     * Returns the unit that the ranges of the tree count in.
     *
     * @return the unit of the document
     */
    @NotNull
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the address of the text in the library.
     *
     * @return the address, such as {@code xini:prelude/collections/list}, also for a source file
     */
    @NotNull
    public ResourceId source() {
        return this.source;
    }

    /**
     * Returns the root folder of the source tree.
     *
     * @return the address of the folder with its final slash, or {@code null} for a text at its library address
     */
    @Nullable
    public String folder() {
        return this.folder;
    }

    /**
     * Looks for the marker in the folders above a document.
     *
     * @param context context of the request
     * @return the address of the folder with its final slash, or {@code null} when no folder has the marker
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static String folder(@NotNull final FeatureContext context) {
        final String path = context.path().value();
        final int scheme = path.indexOf("://");
        if (scheme < 0 || !path.toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            return null;
        }
        int end = path.lastIndexOf('/');
        for (int step = 0; step < MAX_FOLDERS && end >= scheme + "://".length(); step++) {
            final String folder = path.substring(0, end + 1);
            if (exists(context, folder + MARKER)) {
                return isSource(context.text().asString()) ? folder : null;
            }
            end = path.lastIndexOf('/', end - 1);
        }
        return null;
    }

    /**
     * Returns whether the host has a file.
     *
     * @param context context of the request
     * @param address address of the file
     * @return whether the file could be read
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean exists(@NotNull final FeatureContext context, @NotNull final String address) {
        try {
            return context.resolver().load(ResourceId.parse(address), context.cancellation())
                    instanceof LoadResult.Loaded;
        } catch (final IllegalArgumentException malformed) {
            return false;
        }
    }

    /**
     * Derives the library address of a source file from its place below the root.
     *
     * @param value path of the file
     * @param folder root folder with its final slash
     * @return the address, or that of the file itself when its name fits into none
     */
    @NotNull
    static ResourceId address(@NotNull final String value, @NotNull final String folder) {
        final String name = value.substring(folder.length(), value.length() - EXTENSION.length());
        try {
            return ResourceId.parse(LibraryDocuments.PREFIX + (name.startsWith(SINGLE_FILE_MODULES)
                    ? name.substring(SINGLE_FILE_MODULES.length()) : name));
        } catch (final IllegalArgumentException malformed) {
            return ResourceId.parse(value);
        }
    }

    /**
     * Parses a source file of the library, or takes the tree of an earlier request for the same text.
     *
     * @param context context of the request
     * @return the parse in the unit of the document
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static XiniParse parse(@NotNull final FeatureContext context) {
        final Parses parses = context.query(OF_HOST, IdeInputs.WORKSPACE);
        final SourceUnit unit = context.unit();
        final XiniParse known = parses.find(context.path(), unit);
        if (known != null) {
            return known;
        }
        final XiniParse parse = XiniLanguage.library().parse(unit, context.cancellation());
        parses.keep(context.path(), unit, parse);
        return parse;
    }

    /**
     * The last parse of each source file that is open in one host.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Parses {

        /**
         * Largest number of files.
         */
        private static final int MAX_FILES = 64;

        /**
         * The parses, the oldest first.
         */
        @NotNull
        private final Map<VfsPath, Entry> entries = new LinkedHashMap<>();

        /**
         * Creates an empty cache.
         */
        private Parses() {
            // the parses come with the requests
        }

        /**
         * Returns the parse of a unit.
         *
         * @param path path of the file
         * @param unit the unit
         * @return the parse, or {@code null} when the last one is of another unit
         */
        @Nullable
        private synchronized XiniParse find(@NotNull final VfsPath path, @NotNull final SourceUnit unit) {
            final Entry entry = this.entries.get(path);
            return entry != null && entry.unit() == unit ? entry.parse() : null;
        }

        /**
         * Keeps the parse of a unit in the place of an earlier one of the same file.
         *
         * @param path path of the file
         * @param unit the unit
         * @param parse the parse
         */
        private synchronized void keep(@NotNull final VfsPath path, @NotNull final SourceUnit unit,
                                       @NotNull final XiniParse parse) {
            this.entries.remove(path);
            this.entries.put(path, new Entry(unit, parse));
            if (this.entries.size() > MAX_FILES) {
                this.entries.remove(this.entries.keySet().iterator().next());
            }
        }
    }

    /**
     * One parse and the unit that its ranges count in.
     *
     * @param unit the unit
     * @param parse the parse
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Entry(@NotNull SourceUnit unit, @NotNull XiniParse parse) {
    }
}
