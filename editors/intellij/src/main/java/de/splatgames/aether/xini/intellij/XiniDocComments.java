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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the documentation comments of a XINI text and the declaration each of them belongs to.
 *
 * <p>The IDE asks on every change, also for a file the language server does not know yet. So this class reads the text
 * on its own, by the rules of the XINI lexer, and only as far as needed to know where a script runs. Text it does not
 * understand is skipped; it never throws because of what a file contains. Nesting costs memory but no stack.
 *
 * <p>In a script, {@code ///} is documentation in every version. Outside it, {@code ///} before a declaration and
 * {@code //!} at the top document an ordinary file from version 1.1 on, which its first line names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniDocComments {

    /**
     * Number of steps between two looks at whether the work was cancelled, minus one; a power of two minus one.
     */
    private static final int CHECK_MASK = 255;

    /**
     * Greatest length of an attribute to look at.
     */
    private static final int MAX_ATTRIBUTE = 200;

    /**
     * The attribute that states since when a file or a declaration is stable.
     */
    @NotNull
    private static final Pattern STABLE =
            Pattern.compile("#!?\\[\\s*+stable\\s*+\\(\\s*+version\\s*+=\\s*+\"([^\"\\\\]{1,40})\"");

    /**
     * The first line of a file with its version, up to the line end.
     */
    @NotNull
    private static final Pattern VERSION = Pattern.compile("#" + XiniIdentity.FILE_EXTENSION
            + "[ \\t]++([1-9][0-9]{0,3}+)(?:\\.(0|[1-9][0-9]{0,3}+))?+[ \\t]*+(?=[\\r\\n]|\\z)");

    /**
     * Directives that take no documentation comment; every other line with a number sign is a comment or a
     * {@code #define}.
     */
    @NotNull
    private static final @Unmodifiable Set<String> DIRECTIVES = Set.of("xini", "module", "include", "scripts", "undef",
            "if", "ifdef", "ifndef", "elif", "else", "endif", "error", "warning", "region", "endregion", "elifdef",
            "elifndef", "open", "pragma", "once", "require", "schema", "strict", "feature", "preview", "unsafe");

    /**
     * Text to read.
     */
    @NotNull
    private final CharSequence text;

    /**
     * Whether {@code //!} comments count, which document a text of the library.
     */
    private final boolean library;

    /**
     * Whether the version of the file has documentation comments outside its scripts.
     */
    private boolean docs;

    /**
     * Number of {@code #if} lines that the lines read so far have left open. A file comment inside one is refused.
     */
    private int conditions;

    /**
     * Open constructs, the innermost last; empty between two lines of the configuration.
     */
    @NotNull
    private final List<Frame> frames = new ArrayList<>();

    /**
     * Comments found so far.
     */
    @NotNull
    private final List<Found> found = new ArrayList<>();

    /**
     * Comments whose declaration has begun and not ended, the innermost last.
     */
    @NotNull
    private final List<Found> open = new ArrayList<>();

    /**
     * Comment that waits for the first token of its declaration, or {@code null}.
     */
    @Nullable
    private Found waiting;

    /**
     * Offset of the next character to read.
     */
    private int position;

    /**
     * Called at each line and now and then inside a long line; what it throws ends the work.
     */
    @NotNull
    private Runnable checkpoint = () -> { };

    /**
     * End of the last token of a script.
     */
    private int tokenEnd;

    /**
     * Whether nothing but comments and empty lines was read so far.
     */
    private boolean header = true;

    /**
     * Version since which the file is stable, or {@code null} when it does not say so.
     */
    @Nullable
    private String fileSince;

    /**
     * Creates the reader of one text.
     *
     * @param text text to read
     * @param library whether {@code //!} comments count
     */
    private XiniDocComments(@NotNull final CharSequence text, final boolean library) {
        this.text = text;
        this.library = library;
    }

    /**
     * One documentation comment.
     *
     * @param start offset of its first mark
     * @param end end of its last line, without the line break
     * @param ownerStart start of the declaration it belongs to, or {@code -1} for none
     * @param ownerEnd end of that declaration, or {@code -1} for none
     * @param since version of XINI since which the library file or the declaration in it is stable, or {@code null} when
     *        its attributes do not say so
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Comment(int start, int end, int ownerStart, int ownerEnd, @Nullable String since) {
    }

    /**
     * Finds the documentation comments of a text.
     *
     * <p>Directly consecutive lines with {@code ///} form one comment. A line with four slashes, a comment after code
     * and everything inside strings and other comments is none.
     *
     * @param text complete text of a XINI file
     * @param library whether the file is a text of the XINI library, whose header may have {@code //!} comments in
     *        every version, whose attributes may state a version and which is documented only in its script
     * @param inherited version of the module the file belongs to, for the comment of a file that states none itself, or
     *        {@code null} for none
     * @param checkpoint called again and again while reading; what it throws ends the work
     * @return the comments in the order of the text
     * @throws NullPointerException if {@code text} or {@code checkpoint} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<Comment> scan(@NotNull final CharSequence text, final boolean library,
                                            @Nullable final String inherited, @NotNull final Runnable checkpoint) {
        final XiniDocComments reader = new XiniDocComments(Objects.requireNonNull(text, "text"), library);
        reader.read(Objects.requireNonNull(checkpoint, "checkpoint"));
        final List<Comment> comments = new ArrayList<>(reader.found.size());
        for (final Found comment : reader.found) {
            // The first comment of the header speaks for the file.
            final String own = reader.fileSince == null ? inherited : reader.fileSince;
            final String since = comment.head && comments.isEmpty() ? own : comment.since;
            comments.add(new Comment(comment.start, comment.end, comment.ownerStart, comment.ownerEnd, since));
        }
        return List.copyOf(comments);
    }

    /**
     * Tests whether the first line names a version with documentation comments outside scripts, 1.1 or later.
     *
     * @return whether the lines of the configuration are documented; the position is unchanged
     */
    private boolean readsDocs() {
        final int start = this.position;
        if (this.at("#!")) {
            this.skipLine();
            this.lineBreak();
        }
        final Matcher marker = VERSION.matcher(this.text).region(this.position, this.text.length());
        final boolean result = marker.lookingAt() && (!marker.group(1).equals("1")
                || marker.group(2) != null && !marker.group(2).equals("0"));
        this.position = start;
        return result;
    }

    /**
     * Returns the version since which a library file is stable, as its header states it.
     *
     * @param text complete text of the file; only its header is read
     * @return the version, or {@code null} when the header states none
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static String version(@NotNull final CharSequence text) {
        final XiniDocComments reader = new XiniDocComments(Objects.requireNonNull(text, "text"), true);
        reader.skipMark();
        while (reader.header && reader.fileSince == null && reader.frames.isEmpty()
                && reader.position < reader.text.length()) {
            reader.readLine();
        }
        return reader.fileSince;
    }

    /**
     * Tests whether a file is read as XINI and not as plain INI, which has no documentation comments.
     *
     * @param text complete text of the file
     * @param extension extension of its name, or {@code null} for none
     * @return {@code true} for the extension {@code xini} in any ASCII case and for a text that begins with the
     *         {@code #xini} line, also behind a line for a Unix shell
     * @throws NullPointerException if {@code text} is {@code null}
     */
    static boolean isXini(@NotNull final CharSequence text, @Nullable final String extension) {
        if (XiniFiles.supports(extension, false)) {
            return true;
        }
        final XiniDocComments reader = new XiniDocComments(Objects.requireNonNull(text, "text"), false);
        reader.skipMark();
        if (reader.at("#!")) {
            reader.skipLine();
            reader.lineBreak();
        }
        final String marker = "#" + XiniIdentity.FILE_EXTENSION;
        if (!reader.at(marker)) {
            return false;
        }
        reader.position += marker.length();
        final char next = reader.peek(0);
        if (next != '\0' && next != '(' && !isBlank(next) && !isBreak(next)) {
            return false;
        }
        reader.skipBlanks();
        return reader.peek(0) != '=' && reader.peek(0) != ':';
    }

    /**
     * Reads the whole text.
     *
     * @param checkpoint called again and again
     */
    private void read(@NotNull final Runnable checkpoint) {
        this.checkpoint = checkpoint;
        this.skipMark();
        this.docs = !this.library && this.readsDocs();
        int steps = 0;
        while (this.position < this.text.length()) {
            if ((++steps & CHECK_MASK) == 0) {
                checkpoint.run();
            }
            if (this.frames.isEmpty()) {
                this.readLine();
                continue;
            }
            final Frame frame = this.frames.getLast();
            switch (frame.kind) {
                case COMPOSITE -> this.readComposite(frame);
                case TEXT, TEXT_BLOCK -> this.readTemplate(frame);
                default -> this.readScript(frame);
            }
        }
        this.closeOwners(0, 0);
    }

    /**
     * Reads one line of the configuration up to its break, or up to the construct that leaves the line.
     */
    private void readLine() {
        if (this.docs && isBreak(this.peek(0)) && this.beginsLine()) {
            this.waiting = null;
        }
        if (this.lineBreak()) {
            return;
        }
        this.skipBlanks();
        if (this.header && this.library && this.at("//!")) {
            this.addComment(true);
            return;
        }
        if (this.docs && this.readDoc(this.header && this.conditions == 0, true)) {
            return;
        }
        final char first = this.peek(0);
        if (this.position == this.text.length() || isBreak(first)) {
            return;
        }
        if (this.header && this.library && this.at("#![") && this.fileSince == null) {
            this.fileSince = this.since();
        }
        if (first == ';' || first == '#' && !this.readDirective()) {
            this.skipLine();
            return;
        }
        this.header &= first == '#';
        this.beginOwner(0);
        if (first == '[' || first == '#') {
            this.skipLine();
        } else {
            this.readKey();
        }
        if (this.frames.isEmpty()) {
            this.endLine();
        }
    }

    /**
     * Reads a line with {@code //!} or {@code ///} outside a script, when it is one.
     *
     * @param head whether {@code //!} documents the file here
     * @param declaration whether {@code ///} documents a declaration here
     * @return whether the line was read; one that documents nothing is skipped
     */
    private boolean readDoc(final boolean head, final boolean declaration) {
        final boolean file = this.at("//!");
        if (!file && !(this.at("///") && this.peek(3) != '/') || !this.beginsLine()) {
            return false;
        }
        if (file ? head : declaration) {
            this.addComment(file);
        } else {
            this.skipLine();
        }
        // A comment of the file stands above those of its declarations.
        this.header &= file;
        return true;
    }

    /**
     * Looks at a line that begins with a number sign. Behind a directive that takes no documentation, the comment
     * before it belongs to nothing.
     *
     * @return whether the line is a {@code #define} in a file whose declarations are documented
     */
    private boolean readDirective() {
        int end = this.position + 1;
        while (end < this.text.length() && this.text.charAt(end) >= 'a' && this.text.charAt(end) <= 'z') {
            end++;
        }
        final String name = this.text.subSequence(this.position + 1, end).toString();
        if (DIRECTIVES.contains(name)) {
            this.waiting = null;
        }
        if (name.equals("if") || name.equals("ifdef") || name.equals("ifndef")) {
            this.conditions++;
        } else if (name.equals("endif") && this.conditions > 0) {
            this.conditions--;
        }
        return this.docs && name.equals("define");
    }

    /**
     * Gives the comment that waits to the declaration that begins at the current position.
     *
     * @param depth number of open brackets in the innermost construct
     */
    private void beginOwner(final int depth) {
        if (this.waiting != null) {
            this.waiting.ownerStart = this.position;
            this.waiting.level = this.frames.size();
            this.waiting.depth = depth;
            this.open.add(this.waiting);
            this.waiting = null;
        }
    }

    /**
     * Ends a declaration that has ended with its line.
     */
    private void endLine() {
        if (!this.open.isEmpty()) {
            this.tokenEnd = this.position;
            while (isBlank(this.text.charAt(this.tokenEnd - 1))) {
                this.tokenEnd--;
            }
            this.closeOwners(0, 0);
        }
    }

    /**
     * Reads a key with the words before it, or the beginning of a declaration.
     */
    private void readKey() {
        while (this.position < this.text.length()) {
            final char current = this.peek(0);
            if (isBreak(current)) {
                return;
            }
            if (current == ';' || current == '#' || current == '[') {
                this.skipLine();
                return;
            }
            if (current == '"' || current == '\'') {
                this.skipString(current, current == '"');
            } else if (current == ':') {
                this.readType(false);
                return;
            } else if (current == '=') {
                this.position++;
                this.readValue();
                return;
            } else if (isWordStart(current)) {
                final int start = this.position;
                this.skipWord();
                if (this.readDeclaration(start)) {
                    return;
                }
            } else {
                this.position++;
            }
        }
    }

    /**
     * Begins a declaration when the word just read starts one.
     *
     * @param start start of the word, which ends at the current position
     * @return whether a declaration began; the position is unchanged otherwise
     */
    private boolean readDeclaration(final int start) {
        final int end = this.position;
        final String word = this.text.subSequence(start, Math.min(end, start + 7)).toString();
        this.skipBlanks();
        if (word.equals("script") && this.peek(0) == '{') {
            if (!this.open.isEmpty()) {
                // A script takes no documentation, only what it declares.
                this.open.removeLast().ownerStart = -1;
            }
            this.frames.add(new Frame(Kind.HEAD, 0));
            return true;
        }
        if (this.position > end && isWordStart(this.peek(0))) {
            this.skipWord();
            this.skipBlanks();
            final char next = this.peek(0);
            if (word.equals("fn") && next == '(' || word.equals("check") && next == '=' && this.peek(1) != '=') {
                this.frames.add(new Frame(Kind.HEAD, 0));
                return true;
            }
            if (word.equals("unit") && (next == ':' || next == '{')) {
                this.readType(true);
                return true;
            }
        }
        this.position = end;
        return false;
    }

    /**
     * Reads a type and what follows it.
     *
     * @param unit whether the type belongs to a unit, whose body follows in braces, and not to a key
     */
    private void readType(final boolean unit) {
        while (this.position < this.text.length()) {
            final char current = this.peek(0);
            if (isBreak(current)) {
                return;
            }
            if (current == ';' || current == '#') {
                this.skipLine();
                return;
            }
            this.position++;
            if (unit && current == '{') {
                final Frame body = new Frame(Kind.COMPOSITE, 1);
                body.unit = this.docs;
                this.frames.add(body);
                return;
            }
            if (!unit && current == '=') {
                this.readValue();
                return;
            }
        }
    }

    /**
     * Reads the value of a key, from behind the equals sign.
     */
    private void readValue() {
        this.skipBlanks();
        final char first = this.peek(0);
        if (this.at("${")) {
            this.position += 2;
            this.frames.add(new Frame(Kind.VALUE, 1));
        } else if (first == '[' || first == '{') {
            this.position++;
            this.frames.add(new Frame(Kind.COMPOSITE, 1));
        } else {
            if (first == '"' || first == '\'') {
                this.skipText(first);
            }
            this.skipLine();
        }
    }

    /**
     * Reads the next part of a list, a map or the body of a unit.
     *
     * @param frame the construct
     */
    private void readComposite(@NotNull final Frame frame) {
        final char current = this.peek(0);
        if (this.docs && this.readDoc(false, frame.unit && frame.depth == 1)) {
            return;
        }
        if (frame.unit && frame.depth == 1) {
            this.readUnit(current);
        }
        if (current == '"' || current == '\'') {
            this.skipText(current);
        } else if (current == ';' || current == '#') {
            this.skipLine();
            return;
        } else if (this.at("${")) {
            this.position += 2;
            this.frames.add(new Frame(Kind.VALUE, 1));
        } else if (current == '[' || current == '{') {
            this.position++;
            frame.depth++;
        } else if (current == ']' || current == '}') {
            this.position++;
            frame.depth--;
            if (frame.depth == 0) {
                this.leave();
                return;
            }
        } else {
            this.position++;
            if (!isBlank(current) && !isBreak(current) && current != ',' && current != '=') {
                while (this.position < this.text.length() && !isBlank(this.peek(0)) && !isBreak(this.peek(0))
                        && ",]}=;#".indexOf(this.peek(0)) < 0) {
                    this.position++;
                }
            }
        }
        if (!isBlank(current) && !isBreak(current) && current != ',') {
            this.tokenEnd = this.position;
        }
    }

    /**
     * Begins or ends a unit in the body of a unit declaration.
     *
     * @param current next character of the body
     */
    private void readUnit(final char current) {
        if (current == ',' || isBreak(current)) {
            this.closeOwners(this.frames.size(), 1);
            if (isBreak(current) && this.beginsLine()) {
                this.waiting = null;
            }
        } else if (!isBlank(current) && ";#]}".indexOf(current) < 0) {
            this.beginOwner(1);
        }
    }

    /**
     * Reads the next part of a double-quoted text of a script.
     *
     * @param frame the text
     */
    private void readTemplate(@NotNull final Frame frame) {
        final boolean block = frame.kind == Kind.TEXT_BLOCK;
        while (this.position < this.text.length()) {
            final char current = this.peek(0);
            if (current == '\\') {
                final boolean inserted = this.peek(1) == '{';
                this.position = Math.min(this.position + (isBreak(this.peek(1)) ? 1 : 2), this.text.length());
                if (inserted) {
                    this.tokenEnd = this.position;
                    this.frames.add(new Frame(Kind.INSERT, 1));
                    return;
                }
            } else if (block ? this.at("\"\"\"") : current == '"') {
                this.position += block ? 3 : 1;
                this.tokenEnd = this.position;
                this.frames.removeLast();
                return;
            } else if (!block && isBreak(current)) {
                this.tokenEnd = this.position;
                this.frames.removeLast();
                return;
            } else {
                this.checkLine();
                this.position++;
            }
        }
        this.tokenEnd = this.position;
    }

    /**
     * Reads the next token or comment of a script.
     *
     * @param frame the part of the script
     */
    private void readScript(@NotNull final Frame frame) {
        final char current = this.peek(0);
        if (isBlank(current)) {
            this.skipBlanks();
        } else if (isBreak(current)) {
            if (frame.kind.line && frame.depth == 0) {
                this.leave();
            } else {
                this.lineBreak();
            }
        } else if (this.at("//")) {
            if (this.peek(2) == '/' && this.peek(3) != '/' && this.beginsLine()) {
                this.addComment(false);
            } else {
                this.skipLine();
            }
        } else if (this.at("/*")) {
            this.skipBlockComment();
        } else if (this.at("#![")) {
            this.skipAttribute();
        } else if (current == '#' && this.peek(1) != '[') {
            this.skipLine();
        } else {
            this.readToken(frame, current);
        }
    }

    /**
     * Reads one token of a script.
     *
     * @param frame the part of the script
     * @param current first character of the token
     */
    private void readToken(@NotNull final Frame frame, final char current) {
        if (current == '}' || current == ')' || current == ']') {
            this.readEnd(frame, current);
            return;
        }
        this.beginOwner(frame.depth);
        final Found owner = this.owner(frame);
        if (current == '#' && this.library && owner != null && owner.brackets == 0 && owner.since == null) {
            owner.since = this.since();
        }
        if (current == ',' && this.endsLine()) {
            this.closeOwner(frame);
        }
        if (current == '"') {
            final boolean block = this.at("\"\"\"");
            this.position += block ? 3 : 1;
            this.frames.add(new Frame(block ? Kind.TEXT_BLOCK : Kind.TEXT, 0));
        } else if (current == '\'') {
            if (this.at("'''")) {
                this.skipBlock("'''", false);
            } else {
                this.skipString(current, false);
            }
        } else if (isWordStart(current)) {
            this.skipWord();
        } else {
            final boolean value = this.at("${");
            this.position += value ? 2 : 1;
            this.readSign(frame, value ? '{' : current);
        }
        this.tokenEnd = this.position;
        if (current == ';') {
            this.closeOwner(frame);
        }
    }

    /**
     * Reads the version in the attribute {@code stable} at the current position, without moving on.
     *
     * @return the version, or {@code null} when the attribute is another one or names no version
     */
    @Nullable
    private String since() {
        int end = this.position;
        while (end < this.text.length() && end - this.position < MAX_ATTRIBUTE && !isBreak(this.text.charAt(end))) {
            end++;
        }
        final Matcher matcher = STABLE.matcher(this.text.subSequence(this.position, end));
        return matcher.lookingAt() ? matcher.group(1) : null;
    }

    /**
     * Follows a sign of a script that opens something.
     *
     * <p>Round and square brackets count for the construct only where a line break may end it. Elsewhere they count for
     * the declaration, so that a missing one does not hide the end of the script while somebody writes.
     *
     * @param frame the part of the script
     * @param sign first character of the sign, which was read
     */
    private void readSign(@NotNull final Frame frame, final char sign) {
        if (frame.kind == Kind.HEAD && frame.depth == 0 && (sign == '{' || sign == '=')) {
            frame.kind = sign == '{' ? Kind.BLOCK : Kind.LINE;
        }
        if (sign == '{') {
            frame.depth++;
        } else if (sign == '(' || sign == '[') {
            final Found owner = this.owner(frame);
            if (frame.kind.line) {
                frame.depth++;
            } else if (owner != null) {
                owner.brackets++;
            }
        }
    }

    /**
     * Follows a closing bracket of a script.
     *
     * @param frame the part of the script
     * @param sign the bracket, not read yet
     */
    private void readEnd(@NotNull final Frame frame, final char sign) {
        this.waiting = null;
        final boolean counts = sign == '}' || frame.kind.line;
        final Found owner = this.owner(frame);
        if (!counts && owner != null && owner.brackets > 0) {
            owner.brackets--;
        } else if (counts || owner != null) {
            // What has begun inside the bracket ends before it.
            this.closeOwners(this.frames.size(), frame.depth);
        }
        this.position++;
        this.tokenEnd = this.position;
        if (!counts) {
            return;
        }
        if (frame.depth > 0) {
            frame.depth--;
        }
        if (sign == '}') {
            this.closeOwner(frame);
            if (frame.depth == 0 && !frame.kind.line) {
                this.leave();
            }
        }
    }

    /**
     * Leaves the innermost construct. Behind the last one, the rest of the line has no meaning for this class.
     */
    private void leave() {
        this.closeOwners(this.frames.size(), 0);
        final Frame left = this.frames.removeLast();
        if (left.kind == Kind.COMPOSITE) {
            this.tokenEnd = this.position;
        }
        if (this.frames.isEmpty()) {
            this.waiting = null;
            this.closeOwners(0, 0);
            this.skipLine();
        }
    }

    /**
     * Returns the declaration that has begun at the present nesting.
     *
     * @param frame the innermost construct
     * @return the declaration, or {@code null} when the innermost one began further outside
     */
    @Nullable
    private Found owner(@NotNull final Frame frame) {
        final Found last = this.open.isEmpty() ? null : this.open.getLast();
        return last != null && last.level == this.frames.size() && last.depth == frame.depth ? last : null;
    }

    /**
     * Ends the declaration of the present nesting at the end of the last token, unless a bracket of it is open.
     *
     * @param frame the innermost construct
     */
    private void closeOwner(@NotNull final Frame frame) {
        final Found owner = this.owner(frame);
        if (owner != null && owner.brackets == 0) {
            this.closeOwners(owner.level, owner.depth);
        }
    }

    /**
     * Ends the declarations that have begun at a nesting or deeper, at the end of the last token.
     *
     * @param level number of open constructs
     * @param depth number of open brackets in the innermost of them
     */
    private void closeOwners(final int level, final int depth) {
        while (!this.open.isEmpty()) {
            final Found last = this.open.getLast();
            if (last.level < level || last.level == level && last.depth < depth) {
                return;
            }
            last.ownerEnd = Math.max(this.tokenEnd, last.ownerStart + 1);
            this.open.removeLast();
        }
    }

    /**
     * Adds the line of a comment, to the comment of the line before when there is one.
     *
     * @param head whether the comment documents the text and not a declaration
     */
    private void addComment(final boolean head) {
        final int start = this.position;
        this.skipLine();
        final Found last = this.found.isEmpty() ? null : this.found.getLast();
        if (last != null && last.head == head && this.follows(last.end, start)) {
            last.end = this.position;
            return;
        }
        final Found comment = new Found(start, this.position, head);
        this.found.add(comment);
        this.waiting = head ? null : comment;
    }

    /**
     * Tests whether nothing but one line break and blanks lies between two places.
     *
     * @param end end of a line
     * @param start later place
     * @return whether the place is on the next line, with blanks before it
     */
    private boolean follows(final int end, final int start) {
        int at = end;
        if (this.text.charAt(at) == '\r') {
            at++;
        }
        if (this.text.charAt(at) == '\n') {
            at++;
        }
        while (at < start && isBlank(this.text.charAt(at))) {
            at++;
        }
        return at == start;
    }

    /**
     * Tests whether only blanks lie before the current position on its line.
     *
     * @return whether the position is the first on its line that is not blank
     */
    private boolean beginsLine() {
        int at = this.position;
        while (at > 0 && isBlank(this.text.charAt(at - 1))) {
            at--;
        }
        return at == 0 || isBreak(this.text.charAt(at - 1));
    }

    /**
     * Tests whether only blanks or a comment follow the current character on its line.
     *
     * @return whether the character is the last token of the line
     */
    private boolean endsLine() {
        int at = this.position + 1;
        while (at < this.text.length() && isBlank(this.text.charAt(at))) {
            at++;
        }
        return at == this.text.length() || isBreak(this.text.charAt(at))
                || this.text.charAt(at) == '/' && at + 1 < this.text.length() && this.text.charAt(at + 1) == '/';
    }

    /**
     * Skips a byte order mark at the beginning.
     */
    private void skipMark() {
        if (this.peek(0) == '\uFEFF') {
            this.position++;
        }
    }

    /**
     * Skips the rest of the line, without its break.
     */
    private void skipLine() {
        while (this.position < this.text.length() && !isBreak(this.text.charAt(this.position))) {
            this.position++;
        }
    }

    /**
     * Looks for cancellation when the current character ends a line, inside a block that spans several.
     */
    private void checkLine() {
        if (isBreak(this.peek(0))) {
            this.checkpoint.run();
        }
    }

    /**
     * Skips an attribute written as {@code #![...]} in a script: up to its closing bracket, or to the end of the line.
     * Brackets inside nest, and a string inside may hold a bracket.
     */
    private void skipAttribute() {
        this.position += 3;
        int depth = 1;
        while (this.position < this.text.length() && depth > 0 && !isBreak(this.peek(0))) {
            final char next = this.text.charAt(this.position);
            if (next == '"') {
                this.position++;
                while (this.position < this.text.length() && this.peek(0) != '"' && !isBreak(this.peek(0))) {
                    this.position += this.peek(0) == '\\' ? 2 : 1;
                }
                this.position = Math.min(this.position, this.text.length());
                if (this.position < this.text.length() && this.peek(0) == '"') {
                    this.position++;
                }
                continue;
            }
            depth += next == '[' ? 1 : next == ']' ? -1 : 0;
            this.position++;
        }
        this.position = Math.min(this.position, this.text.length());
    }

    /**
     * Skips spaces and tabs.
     */
    private void skipBlanks() {
        while (isBlank(this.peek(0))) {
            this.position++;
        }
    }

    /**
     * Skips a word.
     */
    private void skipWord() {
        while (this.position < this.text.length()) {
            final int point = Character.codePointAt(this.text, this.position);
            if (point != '-' && !Character.isUnicodeIdentifierPart(point)
                    || point == '-' && this.frames.size() > 0) {
                return;
            }
            this.position += Character.charCount(point);
        }
    }

    /**
     * Skips a comment between {@code /*} and its end, with the comments inside it.
     */
    private void skipBlockComment() {
        int depth = 0;
        while (this.position < this.text.length()) {
            if (this.at("/*")) {
                depth++;
                this.position += 2;
            } else if (this.at("*/")) {
                depth--;
                this.position += 2;
                if (depth == 0) {
                    return;
                }
            } else {
                this.checkLine();
                this.position++;
            }
        }
    }

    /**
     * Skips a quoted text of the configuration, on one line or over several.
     *
     * @param quote its quote
     */
    private void skipText(final char quote) {
        final String block = String.valueOf(quote).repeat(3);
        if (this.at(block)) {
            this.skipBlock(block, quote == '"');
        } else {
            this.skipString(quote, quote == '"');
        }
    }

    /**
     * Skips a quoted text that ends on its line at the latest.
     *
     * @param quote its quote
     * @param escapes whether a backslash takes the meaning of the next character away
     */
    private void skipString(final char quote, final boolean escapes) {
        this.position++;
        while (this.position < this.text.length() && !isBreak(this.peek(0))) {
            final char current = this.text.charAt(this.position);
            this.position++;
            if (current == quote) {
                return;
            }
            if (escapes && current == '\\' && this.position < this.text.length() && !isBreak(this.peek(0))) {
                this.position++;
            }
        }
    }

    /**
     * Skips a quoted text over several lines.
     *
     * @param quotes its three quotes
     * @param escapes whether a backslash takes the meaning of the next character away
     */
    private void skipBlock(@NotNull final String quotes, final boolean escapes) {
        this.position += quotes.length();
        while (this.position < this.text.length()) {
            if (this.at(quotes)) {
                this.position += quotes.length();
                return;
            }
            this.checkLine();
            final boolean escape = escapes && this.peek(0) == '\\';
            this.position = Math.min(this.position + (escape ? 2 : 1), this.text.length());
        }
    }

    /**
     * Reads a line break when there is one.
     *
     * @return whether there was one
     */
    private boolean lineBreak() {
        final char current = this.peek(0);
        if (!isBreak(current)) {
            return false;
        }
        this.checkpoint.run();
        this.position += current == '\r' && this.peek(1) == '\n' ? 2 : 1;
        return true;
    }

    /**
     * Tests whether some characters come next.
     *
     * @param expected the characters
     * @return whether the text goes on with them
     */
    private boolean at(@NotNull final String expected) {
        if (this.position + expected.length() > this.text.length()) {
            return false;
        }
        for (int index = 0; index < expected.length(); index++) {
            if (this.text.charAt(this.position + index) != expected.charAt(index)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a character that comes next.
     *
     * @param ahead number of characters before it
     * @return the character, or the null character behind the end
     */
    private char peek(final int ahead) {
        return this.position + ahead < this.text.length() ? this.text.charAt(this.position + ahead) : '\0';
    }

    /**
     * Tests whether a word can begin at the current position.
     *
     * @param current character at the current position
     * @return whether it is a letter, a digit or an underscore
     */
    private boolean isWordStart(final char current) {
        return current == '_' || current >= '0' && current <= '9' || this.position < this.text.length()
                && Character.isUnicodeIdentifierStart(Character.codePointAt(this.text, this.position));
    }

    /**
     * Tests whether a character is a space or a tab.
     *
     * @param character character to test
     * @return whether it is blank
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Tests whether a character belongs to a line break.
     *
     * @param character character to test
     * @return whether it ends a line
     */
    private static boolean isBreak(final char character) {
        return character == '\n' || character == '\r';
    }

    /**
     * The constructs that may go over several lines or that hold a script.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Kind {

        /**
         * A list, a map or the body of a unit in the configuration.
         */
        COMPOSITE(false),

        /**
         * The beginning of a script, a function or a check, up to its body.
         */
        HEAD(true),

        /**
         * A body behind an equals sign, which ends with its line.
         */
        LINE(true),

        /**
         * A body in braces.
         */
        BLOCK(false),

        /**
         * A value that a script computes.
         */
        VALUE(false),

        /**
         * A part of a text that a script computes.
         */
        INSERT(false),

        /**
         * A double-quoted text of a script on one line.
         */
        TEXT(false),

        /**
         * A double-quoted text of a script over several lines.
         */
        TEXT_BLOCK(false);

        /**
         * Whether a line break outside brackets ends the construct.
         */
        private final boolean line;

        /**
         * Creates a kind.
         *
         * @param line whether a line break outside brackets ends the construct
         */
        Kind(final boolean line) {
            this.line = line;
        }
    }

    /**
     * One open construct.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Frame {

        /**
         * Kind of the construct, which changes when the body of a declaration begins.
         */
        @NotNull
        private Kind kind;

        /**
         * Number of open brackets, with the one that began the construct, as far as they matter for its end.
         */
        private int depth;

        /**
         * Whether the construct is the body of a unit, whose units may have documentation.
         */
        private boolean unit;

        /**
         * Creates a construct.
         *
         * @param kind its kind
         * @param depth number of open brackets
         */
        private Frame(@NotNull final Kind kind, final int depth) {
            this.kind = kind;
            this.depth = depth;
        }
    }

    /**
     * One comment while the text is read.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Found {

        /**
         * Offset of the first mark.
         */
        private final int start;

        /**
         * Whether the comment documents the text and not a declaration.
         */
        private final boolean head;

        /**
         * End of the last line so far.
         */
        private int end;

        /**
         * Start of the declaration, or {@code -1}.
         */
        private int ownerStart = -1;

        /**
         * End of the declaration, or {@code -1}.
         */
        private int ownerEnd = -1;

        /**
         * Number of open constructs where the declaration begins.
         */
        private int level;

        /**
         * Number of open brackets where the declaration begins.
         */
        private int depth;

        /**
         * Number of round and square brackets of the declaration that are open.
         */
        private int brackets;

        /**
         * Version since which the declaration is stable, or {@code null} when it does not say so.
         */
        @Nullable
        private String since;

        /**
         * Creates a comment of one line.
         *
         * @param start offset of its mark
         * @param end end of its line
         * @param head whether it documents the text
         */
        private Found(final int start, final int end, final boolean head) {
            this.start = start;
            this.end = end;
            this.head = head;
        }
    }
}
