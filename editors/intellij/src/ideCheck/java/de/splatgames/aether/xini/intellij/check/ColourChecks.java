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

package de.splatgames.aether.xini.intellij.check;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.TypedAction;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.editor.impl.DocumentMarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Checks that a file has its colours before the server answers and keeps them afterwards.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ColourChecks {

    /**
     * Text with most kinds of tokens and each place at which the server knows more than the lexer.
     */
    @NotNull
    private static final String TEXT = """
            #xini 1.1
            #scripts allow
            ; A comment.
            unit Ticks: long { t = 1, sec = 20t }
            [server]
            secret password: string = 'abc'
            port: int = 8080
            wait: Ticks = 40sec
            script {
                /// Doubles.
                fn twice(n: int) -> int {
                    let text = "a \\{ n } b"; // text
                    let pause = 40sec;
                    match n { small @ 1 => small, _ => n * 2 }
                }
            }
            copy = ${ twice(root.server.port) }
            """;

    /**
     * Names of the colours that the lexer gives; every other one belongs to a name that only the server knows.
     */
    @NotNull
    private static final Set<String> OF_THE_LEXER = Set.of("XINI_SECTION", "XINI_KEY", "XINI_DIRECTIVE",
            "XINI_DECORATOR", "XINI_MODIFIER", "XINI_KEYWORD", "XINI_STRING", "XINI_NUMBER", "XINI_COMMENT",
            "XINI_DOC_COMMENT", "XINI_OPERATOR", "XINI_BUILTIN_TYPE");

    /**
     * Differences between the lexer and the server that the meaning of the file decides, besides uncoloured names.
     */
    @NotNull
    private static final Set<String> MEANINGS = Set.of("XINI_NUMBER XINI_UNIT", "XINI_DECORATOR XINI_OPERATOR");

    /**
     * Check that counts the failures.
     */
    @NotNull
    private final LibraryIdeCheck check;

    /**
     * Creates the checks.
     *
     * @param check check that counts the failures
     */
    ColourChecks(@NotNull final LibraryIdeCheck check) {
        this.check = check;
    }

    /**
     * Runs the checks.
     *
     * @param project project with a running language server
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    void check(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor editor = LibraryIdeCheck.openText(project, directory.resolve("config/colours.xini"), TEXT);
        final List<Part> first = LibraryIdeCheck.read(() -> lexerParts(editor));
        final List<String> shown = texts(editor, first);
        this.check.expect("a file has its colours when it opens", shown.containsAll(List.of("#xini XINI_DIRECTIVE",
                "; A comment. XINI_COMMENT", "server XINI_SECTION", "secret XINI_MODIFIER", "password XINI_KEY",
                "'abc' XINI_STRING", "/// Doubles. XINI_DOC_COMMENT", "fn XINI_KEYWORD",
                "// text XINI_COMMENT", "-> XINI_OPERATOR")), shown);
        this.check.expect("the lexer colours no name but that of a built-in type", onlyLexerColours(shown), shown);
        this.checkTyping(project, this.checkSteady(project, editor, "twice XINI_FUNCTION_CALL"));
        this.checkLongFile(project, directory);
    }

    /**
     * Tells whether some colours are all colours of the lexer.
     *
     * @param colours coloured parts, each with its text, a space and the name of its colour
     * @return whether there are some and no name but that of a built-in type has one
     */
    static boolean onlyLexerColours(@NotNull final List<String> colours) {
        return !colours.isEmpty() && colours.stream().allMatch((@NotNull final String colour) ->
                OF_THE_LEXER.contains(colour.substring(colour.lastIndexOf(' ') + 1)));
    }

    /**
     * Waits for the server and compares its colours with those below them.
     *
     * @param project project of the editor
     * @param shown editor of the file
     * @param last colour that shows that the server has answered
     * @return the editor that shows the file now
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private Editor checkSteady(@NotNull final Project project, @NotNull final Editor shown, @NotNull final String last)
            throws Exception {
        final Editor editor = this.check.awaitServerColours("the server colours the file", project, shown,
                (@NotNull final List<String> colours) -> colours.contains(last));
        final List<String> changed = LibraryIdeCheck.read(() -> {
            final List<String> found = new ArrayList<>();
            for (final Part above : serverParts(project, editor)) {
                for (final Part below : lexerParts(editor)) {
                    if (below.start() < above.end() && above.start() < below.end()
                            && !below.colour().equals(above.colour())
                            && !MEANINGS.contains(below.colour() + " " + above.colour())) {
                        found.add(above + " above " + below);
                    }
                }
            }
            return found;
        });
        this.check.expect("no colour changes when the server answers", changed.isEmpty(), changed);
        return editor;
    }

    /**
     * Checks that each character has its colour in the moment it is typed and keeps it.
     *
     * @param project project of the editor
     * @param editor editor
     * @throws Exception if the IDE cannot answer
     */
    private void checkTyping(@NotNull final Project project, @NotNull final Editor editor) throws Exception {
        final List<String> typed = new ArrayList<>();
        final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project)
                .add(CommonDataKeys.EDITOR, editor).add(CommonDataKeys.VIRTUAL_FILE,
                        FileDocumentManager.getInstance().getFile(editor.getDocument())).build();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(editor.getDocument().getTextLength());
            for (final char key : "x = \"a\"".toCharArray()) {
                CommandProcessor.getInstance().executeCommand(project, () ->
                        TypedAction.getInstance().actionPerformed(editor, key, context), "Keys", null);
                final int offset = editor.getCaretModel().getOffset() - 1;
                typed.add(key + " " + lexerParts(editor).stream().filter((@NotNull final Part part) ->
                        part.start() <= offset && offset < part.end()).map(Part::colour).findFirst().orElse(""));
            }
        });
        this.check.expect("each character has its colour when it is typed", typed.equals(List.of("x XINI_KEY", "  ",
                "= XINI_OPERATOR", "  ", "\" XINI_STRING", "a XINI_STRING", "\" XINI_STRING")), typed);
        this.checkSteady(project, editor, "\"a\" XINI_STRING");
    }

    /**
     * Measures how long a character takes until it has its colour, in long files.
     *
     * @param project project of the files
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkLongFile(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        for (final int lines : new int[]{5_000, 50_000}) {
            final StringBuilder text = new StringBuilder("#xini 1\nscript {\n");
            for (int line = 0; line < lines; line++) {
                text.append("    fn f").append(line).append("(n: int) -> int { n * 2 + 1 }\n");
            }
            final Editor editor = LibraryIdeCheck.openText(project,
                    directory.resolve("config/colours" + lines + ".xini"), text.append("}\n").toString());
            final List<Long> times = new ArrayList<>();
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final int middle = text.indexOf("n * 2", text.length() / 2);
                for (int round = 0; round < 21; round++) {
                    final long start = System.nanoTime();
                    CommandProcessor.getInstance().executeCommand(project, () -> ApplicationManager.getApplication()
                            .runWriteAction(() -> editor.getDocument().insertString(middle, "1")), "Key", null);
                    ((EditorEx) editor).getHighlighter().createIterator(middle).getTextAttributesKeys();
                    times.add((System.nanoTime() - start) / 1_000);
                }
            });
            final long first = times.getFirst();
            times.sort(null);
            final long median = times.get(times.size() / 2);
            LibraryIdeCheck.say("a character in " + lines + " lines has its colour: first " + first + " us, median "
                    + median + " us, longest " + times.getLast() + " us");
            this.check.expectQuick("colouring a character in " + lines + " lines", 1_000, median);
        }
    }

    /**
     * Returns the coloured parts of an editor that come from the lexer.
     *
     * @param editor editor
     * @return the parts in their order
     */
    @NotNull
    private static List<Part> lexerParts(@NotNull final Editor editor) {
        final List<Part> parts = new ArrayList<>();
        for (final HighlighterIterator part = ((EditorEx) editor).getHighlighter().createIterator(0); !part.atEnd();
                part.advance()) {
            for (final TextAttributesKey key : part.getTextAttributesKeys()) {
                parts.add(new Part(part.getStart(), part.getEnd(), key.getExternalName()));
            }
        }
        return parts;
    }

    /**
     * Returns the coloured parts of an editor that come from the language server.
     *
     * @param project project of the editor
     * @param editor editor
     * @return the parts
     */
    @NotNull
    static List<Part> serverParts(@NotNull final Project project, @NotNull final Editor editor) {
        final List<Part> parts = new ArrayList<>();
        for (final RangeHighlighter part : DocumentMarkupModel.forDocument(editor.getDocument(), project, true)
                .getAllHighlighters()) {
            final HighlightInfo info = HighlightInfo.fromRangeHighlighter(part);
            if (info != null && info.forcedTextAttributesKey != null) {
                parts.add(new Part(part.getStartOffset(), part.getEndOffset(),
                        info.forcedTextAttributesKey.getExternalName()));
            }
        }
        return parts;
    }

    /**
     * Returns parts of an editor as texts.
     *
     * @param editor editor
     * @param parts parts of its text
     * @return for each part its text, a space and the name of its colour
     */
    @NotNull
    static List<String> texts(@NotNull final Editor editor, @NotNull final List<Part> parts) {
        final CharSequence text = editor.getDocument().getImmutableCharSequence();
        return parts.stream().map((@NotNull final Part part) ->
                text.subSequence(part.start(), part.end()) + " " + part.colour()).toList();
    }

    /**
     * A part of a text with a colour.
     *
     * @param start offset of its first character
     * @param end offset after its last character
     * @param colour name of the colour
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Part(int start, int end, @NotNull String colour) {
    }
}
