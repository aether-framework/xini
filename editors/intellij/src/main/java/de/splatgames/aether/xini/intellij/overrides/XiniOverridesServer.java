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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.customization.LspCodeActionsSupport;
import com.intellij.platform.lsp.api.customization.LspDiagnosticsSupport;
import com.intellij.ui.ColorUtil;
import com.intellij.util.TimeoutUtil;
import com.intellij.util.ui.UIUtil;
import kotlin.Unit;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest;
import org.eclipse.lsp4j.services.LanguageServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The language server with the requests that only XINI has.
 *
 * <p>The platform speaks to a language server through LSP4J and creates the connection from this interface. It is the
 * only type of the plugin that names LSP4J, which the platform may replace one day: the static
 * methods take and return nothing of it, and the answers have types of their own.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public interface XiniOverridesServer extends LanguageServer {

    /**
     * Longest time to wait for an answer in milliseconds. The server ends a long search by itself before that.
     */
    int TIMEOUT_MILLIS = 5_000;

    /**
     * Longest time to wait for a documentation in milliseconds, the time the platform gives to a hover.
     */
    int DOCUMENTATION_MILLIS = 300;

    /**
     * Longest time to wait for a search in the whole workspace in milliseconds.
     */
    int SEARCH_MILLIS = 15_000;

    /**
     * How often the server is asked which files a rename would change. Its errors are for a moment only.
     */
    int RENAME_ATTEMPTS = 3;

    /**
     * Time before the last of these attempts in milliseconds.
     */
    int RENAME_PAUSE_MILLIS = 200;

    /**
     * Asks which keys of a document override another one and which are overridden.
     *
     * @param params the document
     * @return the answer of the server
     */
    @JsonRequest("xini/keyOverrides")
    @NotNull
    CompletableFuture<Answer> keyOverrides(@NotNull Params params);

    /**
     * Asks for the documentation at a place, in its parts.
     *
     * @param params the document and the place
     * @return the answer of the server as maps, lists, strings, numbers and booleans
     */
    @JsonRequest("xini/documentation")
    @NotNull
    CompletableFuture<Map<String, Object>> documentation(@NotNull NameParams params);

    /**
     * Asks a running server for the documentation at a place and waits for its answer for a short time.
     *
     * @param client client of the server
     * @param file the document
     * @param line zero-based line
     * @param character number of UTF-16 units before the place in its line
     * @return the members of the answer, or {@code null} when there is no documentation, when the server needs too
     *         long and when it answers with an error
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static Map<String, Object> document(@NotNull final LspClient client, @NotNull final VirtualFile file,
                                        final int line, final int character) {
        final NameParams params = new NameParams(client.getDocumentIdentifier(file), line, character, null);
        return client.sendRequestSync(DOCUMENTATION_MILLIS,
                server -> ((XiniOverridesServer) server).documentation(params));
    }

    /**
     * Asks for the declaration and the uses of a name.
     *
     * @param params the place of the name
     * @return the places and whether some may be missing, {@code null} for a document that the server does not know
     */
    @JsonRequest("xini/uses")
    @NotNull
    CompletableFuture<@Nullable UsesAnswer> usesOfName(@NotNull NameParams params);

    /**
     * Asks which files a rename would change. Nothing is changed.
     *
     * @param params the place of the name and the new name
     * @return the addresses of the files, {@code null} when the rename is refused
     */
    @JsonRequest("xini/renameFiles")
    @NotNull
    CompletableFuture<@Nullable List<String>> filesOfRename(@NotNull NameParams params);

    /**
     * Asks for the layout of a text. The server does not keep the text.
     *
     * @param params the text and the indentation
     * @return the new text and the reason for what stays
     */
    @JsonRequest("xini/format")
    @NotNull
    CompletableFuture<FormatAnswer> layoutOf(@NotNull FormatParams params);

    /**
     * Asks for the messages of a document again, and for all later ones until its text changes, without the version of
     * the document.
     *
     * @param params the document
     * @return an answer without a content
     */
    @JsonRequest("xini/publishAgain")
    @NotNull
    CompletableFuture<@Nullable Object> messagesAgain(@NotNull Params params);

    /**
     * Has the closed files that a document includes compared with the disk. The server reads a changed one again and
     * sends the new messages.
     *
     * @param params the document
     * @return an answer without a content
     */
    @JsonRequest("xini/readAgain")
    @NotNull
    CompletableFuture<@Nullable Object> filesAgain(@NotNull Params params);

    /**
     * Asks a running server once and waits for its answer. Needs a background thread without read access.
     *
     * @param client client of the server
     * @param file the document
     * @return the answer, or {@code null} when the server does not run, needs too long or answers with an error
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static KeyOverrides ask(@NotNull final LspClient client, @NotNull final VirtualFile file) {
        final Params params = new Params(client.getDocumentIdentifier(file));
        final Answer answer = client.sendRequestSync(TIMEOUT_MILLIS,
                server -> ((XiniOverridesServer) server).keyOverrides(params));
        return answer == null ? null : answer.read();
    }

    /**
     * Asks for the declaration and the uses of a name and waits for the answer. Needs a background thread without read
     * access.
     *
     * @param client client of the server
     * @param file the document
     * @param line line of the name, counted from 0
     * @param character character in the line, counted from 0
     * @return the places, or {@code null} when the server needs too long, answers with an error or does not know the
     *         document
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static Uses uses(@NotNull final LspClient client, @NotNull final VirtualFile file, final int line,
                     final int character) {
        final NameParams params = new NameParams(client.getDocumentIdentifier(file), line, character, null);
        final UsesAnswer answer = client.sendRequestSync(SEARCH_MILLIS,
                server -> ((XiniOverridesServer) server).usesOfName(params));
        return answer == null ? null : answer.read();
    }

    /**
     * Asks which files a rename would change and waits for the answer. Nothing is changed. Needs a background thread
     * without read access.
     *
     * <p>After an error the server is asked again: it answers with one when a closed file changed on the disk, and has
     * read that file again by the next question. Right after the IDE has read many files again, that question can meet
     * a further change, so the last one comes after a short pause.
     *
     * @param client client of the server
     * @param file the document
     * @param line line of the name, counted from 0
     * @param character character in the line, counted from 0
     * @param name the new name
     * @return the addresses of the files, none when the server refuses, or {@code null} when it needs too long or
     *         answers with an error
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static List<String> renamed(@NotNull final LspClient client, @NotNull final VirtualFile file, final int line,
                                final int character, @NotNull final String name) {
        final NameParams params = new NameParams(client.getDocumentIdentifier(file), line, character, name);
        final AtomicReference<CompletableFuture<?>> sent = new AtomicReference<>();
        for (int attempt = 1; attempt <= RENAME_ATTEMPTS; attempt++) {
            if (attempt == RENAME_ATTEMPTS) {
                ProgressManager.checkCanceled();
                TimeoutUtil.sleep(RENAME_PAUSE_MILLIS);
                ProgressManager.checkCanceled();
            }
            sent.set(null);
            final List<String> addresses = client.sendRequestSync(SEARCH_MILLIS, server -> {
                final CompletableFuture<@Nullable List<String>> answer =
                        ((XiniOverridesServer) server).filesOfRename(params);
                sent.set(answer);
                return answer;
            });
            if (addresses != null) {
                return List.copyOf(addresses);
            }
            // The platform returns nothing for a refusal and for no answer alike.
            final CompletableFuture<?> answer = sent.get();
            if (answer != null && answer.state() == Future.State.SUCCESS) {
                return List.of();
            }
            if (answer == null || answer.state() != Future.State.FAILED) {
                return null;
            }
        }
        return null;
    }

    /**
     * Asks for the layout of a text and waits for the answer. Needs a background thread, but no read access.
     *
     * @param client client of the server
     * @param file file of the text, which the server need not know
     * @param text the text
     * @param lines first and last line of each part to format, counted from 0, or {@code null} for the whole text
     * @param width width of a level
     * @param blanks whether blanks indent
     * @return the answer, or {@code null} when the server needs too long or answers with an error
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    @Nullable
    static Layout format(@NotNull final LspClient client, @NotNull final VirtualFile file, @NotNull final String text,
                         @Nullable final List<int[]> lines, final int width, final boolean blanks) {
        final FormatParams params =
                new FormatParams(client.getDocumentIdentifier(file), text, lines, width, blanks);
        final FormatAnswer answer = client.sendRequestSync(SEARCH_MILLIS,
                server -> ((XiniOverridesServer) server).layoutOf(params));
        return answer == null ? null : new Layout(answer.text, answer.reason);
    }

    /**
     * Asks for the messages of a document again and waits for nothing. The server gets the question between the changes
     * of the document that came before and after it. The {@link Fixes} of the client wait for the answer.
     *
     * <p>After the answer the server compares the files that the document includes with the disk. Nothing waits for
     * that, because it takes longer on a slow disk.
     *
     * @param client client of a server that knows the document
     * @param file the document
     */
    static void publishAgain(@NotNull final LspClient client, @NotNull final VirtualFile file) {
        final Params params = new Params(client.getDocumentIdentifier(file));
        final CompletableFuture<Void> pending = client.getDescriptor().getLspCustomization().getCodeActionsCustomizer()
                instanceof final Fixes fixes ? fixes.answers.ask() : new CompletableFuture<>();
        client.sendNotification(server -> {
            final XiniOverridesServer own = (XiniOverridesServer) server;
            final CompletableFuture<@Nullable Object> answer = own.messagesAgain(params);
            answer.whenComplete((nothing, failure) -> pending.complete(null));
            answer.thenCompose(nothing -> own.filesAgain(params));
            return Unit.INSTANCE;
        });
    }

    /**
     * The quick fixes and intentions of the language server.
     *
     * <p>After {@link #publishAgain} the quick fixes wait a short time for the server. A fix that the server makes
     * before it has read that question names a version of the document that the IDE no longer has, and the IDE would
     * refuse it.
     *
     * <p>The intentions at the caret do not wait. IntelliJ IDEA 2026.2 reads their property while it holds a lock that
     * the thread that draws the IDE takes as well, so a wait there could stop the whole IDE.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Fixes extends LspCodeActionsSupport {

        /**
         * The questions to wait for.
         */
        @NotNull
        private final PendingAnswers answers;

        /**
         * Creates the support.
         */
        public Fixes() {
            this(new PendingAnswers());
        }

        /**
         * Creates the support with a list of questions.
         *
         * @param answers the questions to wait for
         */
        Fixes(@NotNull final PendingAnswers answers) {
            this.answers = answers;
        }

        /**
         * Tells that the server is asked for the fixes of a problem, after a wait for a pending answer.
         *
         * @return always {@code true}
         * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
         */
        @Override
        public boolean getQuickFixesSupport() {
            this.answers.await();
            return true;
        }

        /**
         * Tells that the server is asked for the intentions at the caret, without any wait.
         *
         * @return always {@code true}
         */
        @Override
        public boolean getIntentionActionsSupport() {
            return true;
        }
    }

    /**
     * The look and the texts of the problems that the language server reports.
     *
     * <p>The platform hands over the problems as types of LSP4J. This class reads them, and {@link XiniProblems}
     * decides. The text of a problem has another type in the LSP4J of newer versions of the IDE, so it comes from the
     * platform and never from the problem itself.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Problems extends LspDiagnosticsSupport {

        /**
         * Creates the support.
         */
        public Problems() {
        }

        /**
         * Returns the look of a problem that differs from the usual one of its severity.
         *
         * @param diagnostic the problem
         * @return the look of an unknown symbol for a name that leads nowhere, otherwise what the platform makes of the
         *         marks of the server: grey, struck through or {@code null} for the usual look
         */
        @Override
        @Nullable
        public ProblemHighlightType getSpecialHighlightType(@NotNull final Diagnostic diagnostic) {
            final ProblemHighlightType look = XiniProblems.look(code(diagnostic), this.text(diagnostic));
            return look == null ? super.getSpecialHighlightType(diagnostic) : look;
        }

        /**
         * Returns the text of a problem for the status bar and the list of problems.
         *
         * @param diagnostic the problem
         * @return the text without formatting
         */
        @Override
        @NotNull
        public String getMessage(@NotNull final Diagnostic diagnostic) {
            return XiniProblems.message(code(diagnostic), this.text(diagnostic));
        }

        /**
         * Returns the text of a problem for its tooltip.
         *
         * @param diagnostic the problem
         * @return the text as HTML, in the look that Java gives its problems
         */
        @Override
        @NotNull
        public String getTooltip(@NotNull final Diagnostic diagnostic) {
            return XiniProblems.tooltip(code(diagnostic), this.text(diagnostic),
                    ColorUtil.toHtmlColor(UIUtil.getContextHelpForeground()),
                    EditorColorsManager.getInstance().getGlobalScheme().getEditorFontName(), XiniProblems::find);
        }

        /**
         * Returns the code of a problem.
         *
         * @param diagnostic the problem
         * @return the code, or {@code null} when it has none
         */
        @Nullable
        private static String code(@NotNull final Diagnostic diagnostic) {
            final Either<String, Integer> code = diagnostic.getCode();
            return code == null ? null : code.getLeft();
        }

        /**
         * Returns the text of a problem as the server sent it.
         *
         * <p>The override of this class would give the text in its final form instead.
         *
         * @param diagnostic the problem
         * @return the text, which is empty when there is none
         */
        @NotNull
        private String text(@NotNull final Diagnostic diagnostic) {
            return super.getMessage(diagnostic);
        }
    }

    /**
     * The layout of a text.
     *
     * @param text the new text, or {@code null} when nothing changes
     * @param reason why a part of the text keeps its layout, as the end of a sentence, or {@code null}
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Layout(@Nullable String text, @Nullable String reason) {
    }

    /**
     * A place with a name.
     *
     * @param address address of the file
     * @param line line of the start, counted from 0
     * @param character character of the start in its line, counted from 0
     * @param endLine line of the end, counted from 0
     * @param endCharacter character of the end in its line, which does not belong to the name
     * @param inactive whether it stands in a branch of the preprocessor that is not active
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Use(@NotNull String address, int line, int character, int endLine, int endCharacter, boolean inactive) {
    }

    /**
     * The places of a name.
     *
     * @param places the places that the server found, the declaration among them
     * @param reason why places may be missing, as a sentence, or {@code null} when all are there
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Uses(@NotNull List<Use> places, @Nullable String reason) {
    }

    /**
     * Parameters of the request. The field is written as JSON under its name.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Params {

        /**
         * The document.
         */
        @NotNull
        final TextDocumentIdentifier textDocument;

        /**
         * Creates the parameters.
         *
         * @param textDocument the document
         */
        Params(@NotNull final TextDocumentIdentifier textDocument) {
            this.textDocument = textDocument;
        }
    }

    /**
     * Parameters of the requests about a name. The fields are written as JSON under their names.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class NameParams {

        /**
         * The document.
         */
        @NotNull
        final TextDocumentIdentifier textDocument;

        /**
         * The place of the name.
         */
        @NotNull
        final Position position;

        /**
         * The new name, or {@code null} when the request takes none.
         */
        @Nullable
        final String newName;

        /**
         * Creates the parameters.
         *
         * @param textDocument the document
         * @param line line of the name, counted from 0
         * @param character character in the line, counted from 0
         * @param newName the new name, or {@code null} when the request takes none
         */
        NameParams(@NotNull final TextDocumentIdentifier textDocument, final int line, final int character,
                   @Nullable final String newName) {
            this.textDocument = textDocument;
            this.position = new Position();
            this.position.line = line;
            this.position.character = character;
            this.newName = newName;
        }
    }

    /**
     * Parameters of the request for a layout. The fields are written as JSON under their names.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class FormatParams {

        /**
         * The file of the text.
         */
        @NotNull
        final TextDocumentIdentifier textDocument;

        /**
         * The text.
         */
        @NotNull
        final String text;

        /**
         * The indentation.
         */
        @NotNull
        final FormatOptions options;

        /**
         * The parts to format, or {@code null} for the whole text.
         */
        @Nullable
        final List<Range> ranges;

        /**
         * Creates the parameters.
         *
         * @param textDocument the file of the text
         * @param text the text
         * @param lines first and last line of each part, counted from 0, or {@code null} for the whole text
         * @param width width of a level
         * @param blanks whether blanks indent
         */
        FormatParams(@NotNull final TextDocumentIdentifier textDocument, @NotNull final String text,
                     @Nullable final List<int[]> lines, final int width, final boolean blanks) {
            this.textDocument = textDocument;
            this.text = text;
            this.options = new FormatOptions(width, blanks);
            this.ranges = lines == null ? null : lines.stream().map(FormatParams::range).toList();
        }

        /**
         * Returns whole lines as a range.
         *
         * @param lines first and last line
         * @return the range, which ends in the last line
         */
        @NotNull
        private static Range range(final int @NotNull [] lines) {
            final Range range = new Range();
            range.start = new Position();
            range.start.line = lines[0];
            range.end = new Position();
            range.end.line = lines[1];
            // A range that ends at the first character of a line does not contain that line.
            range.end.character = 1;
            return range;
        }
    }

    /**
     * Indentation of a request. The fields are written as JSON under their names.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class FormatOptions {

        /**
         * Width of a level.
         */
        final int tabSize;

        /**
         * Whether blanks indent.
         */
        final boolean insertSpaces;

        /**
         * Creates the options.
         *
         * @param tabSize width of a level
         * @param insertSpaces whether blanks indent
         */
        FormatOptions(final int tabSize, final boolean insertSpaces) {
            this.tabSize = tabSize;
            this.insertSpaces = insertSpaces;
        }
    }

    /**
     * Answer to the request for a layout. The fields are filled from JSON, so each of them may be missing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class FormatAnswer {

        /**
         * The new text.
         */
        @Nullable
        String text;

        /**
         * Why a part keeps its layout.
         */
        @Nullable
        String reason;

        /**
         * Creates an empty answer, which is then filled.
         */
        FormatAnswer() {
        }
    }

    /**
     * Answer to the request for the uses of a name. The fields are filled from JSON, so each of them may be missing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class UsesAnswer {

        /**
         * The places, sorted by file and position.
         */
        @Nullable
        List<@Nullable NamePlace> places;

        /**
         * Whether the server has read every file that matters.
         */
        boolean complete;

        /**
         * Why places may be missing.
         */
        @Nullable
        String reason;

        /**
         * Creates an empty answer, which is then filled.
         */
        UsesAnswer() {
        }

        /**
         * Returns the answer in the types of the plugin, without the places that lead nowhere.
         *
         * @return the usable part of the answer
         */
        @NotNull
        Uses read() {
            final List<Use> uses = new ArrayList<>();
            for (final NamePlace place : this.places == null ? List.<NamePlace>of() : this.places) {
                if (place != null && place.uri != null && Answer.isRange(place.range)) {
                    final Position start = place.range.start;
                    final Position end = place.range.end;
                    uses.add(new Use(place.uri, start.line, start.character, end.line, end.character,
                            place.inactive));
                }
            }
            return new Uses(uses, this.complete ? null
                    : this.reason == null ? "Not every file was searched, so uses may be missing." : this.reason);
        }
    }

    /**
     * One place of a name in an answer. The fields are filled from JSON, so each of them may be missing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class NamePlace {

        /**
         * Address of the file.
         */
        @Nullable
        String uri;

        /**
         * The part of the file.
         */
        @Nullable
        Range range;

        /**
         * Whether it stands in a branch of the preprocessor that is not active.
         */
        boolean inactive;

        /**
         * Creates an empty place, which is then filled.
         */
        NamePlace() {
        }
    }

    /**
     * Answer of the server. The fields are filled from JSON, so each of them may be missing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Answer {

        /**
         * Whether the server has read every file that matters.
         */
        boolean complete;

        /**
         * The keys in the order of the document.
         */
        @Nullable
        List<@Nullable Key> keys;

        /**
         * Creates an empty answer, which is then filled.
         */
        Answer() {
        }

        /**
         * Returns the answer in the types of the plugin, without the entries that do not have the documented form.
         *
         * @return the usable part of the answer
         */
        @NotNull
        KeyOverrides read() {
            final List<KeyOverrides.Key> read = new ArrayList<>();
            for (final Key key : this.keys == null ? List.<Key>of() : this.keys) {
                if (key != null && key.name != null && isRange(key.range)) {
                    final Position start = key.range.start;
                    final Position end = key.range.end;
                    read.add(new KeyOverrides.Key(key.name, new KeyOverrides.Place(start.line,
                            start.character, end.line, end.character), targets(key.overrides),
                            targets(key.overriddenBy)));
                }
            }
            return new KeyOverrides(this.complete, read);
        }

        /**
         * Returns the places of a list, without those that lead nowhere.
         *
         * @param locations places of the answer, or {@code null} when the list is missing
         * @return the usable places in the same order
         */
        @NotNull
        private static List<KeyOverrides.Target> targets(@Nullable final List<@Nullable Location> locations) {
            final List<KeyOverrides.Target> targets = new ArrayList<>();
            for (final Location location : locations == null ? List.<Location>of() : locations) {
                if (location != null && location.uri != null && isRange(location.range)) {
                    final Position start = location.range.start;
                    targets.add(new KeyOverrides.Target(location.uri, start.line, start.character));
                }
            }
            return targets;
        }

        /**
         * Tells whether a range has both ends and no negative number.
         *
         * @param range range of the answer
         * @return whether it can be used
         */
        private static boolean isRange(@Nullable final Range range) {
            return range != null && isPosition(range.start) && isPosition(range.end);
        }

        /**
         * Tells whether a position is there and has no negative number.
         *
         * @param position position of the answer
         * @return whether it can be used
         */
        private static boolean isPosition(@Nullable final Position position) {
            return position != null && position.line >= 0 && position.character >= 0;
        }
    }

    /**
     * One key of the answer.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Key {

        /**
         * Full name of the key.
         */
        @Nullable
        String name;

        /**
         * Last part of the name in the document.
         */
        @Nullable
        Range range;

        /**
         * Places that the key overrides, the nearest first.
         */
        @Nullable
        List<@Nullable Location> overrides;

        /**
         * Places that override the key, the nearest first.
         */
        @Nullable
        List<@Nullable Location> overriddenBy;

        /**
         * Creates an empty key, which is then filled.
         */
        Key() {
        }
    }

    /**
     * A place in a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Location {

        /**
         * Address of the file.
         */
        @Nullable
        String uri;

        /**
         * The part of the file.
         */
        @Nullable
        Range range;

        /**
         * Creates an empty place, which is then filled.
         */
        Location() {
        }
    }

    /**
     * A part of a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Range {

        /**
         * Its start.
         */
        @Nullable
        Position start;

        /**
         * Its end, which does not belong to it.
         */
        @Nullable
        Position end;

        /**
         * Creates an empty range, which is then filled.
         */
        Range() {
        }
    }

    /**
     * A position in a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    final class Position {

        /**
         * Line, counted from 0.
         */
        int line;

        /**
         * Character in the line, counted from 0.
         */
        int character;

        /**
         * Creates the start of a file, which is then filled.
         */
        Position() {
        }
    }
}
