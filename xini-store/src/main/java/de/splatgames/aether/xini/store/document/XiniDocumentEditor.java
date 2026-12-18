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

package de.splatgames.aether.xini.store.document;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.function.Consumer;

/**
 * Edits the lossless text of one parsed document inside a bounded callback.
 *
 * <p>The editor changes file text rather than a live configuration. It therefore deliberately bypasses
 * {@code read-only}; semantic checks run when a caller reloads or saves the returned document. Unchanged source bytes,
 * including comments, whitespace, line endings, inactive conditional branches, a leading byte-order mark and a
 * trailing end-of-file character, remain exact outside the recorded edit ranges. A fresh parse verifies that edits do
 * not change syntax structure outside those ranges.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=editDocument :
 * final XiniDocument document = XiniDocument.parse("app.xini",
 *         "#xini 1\n[server]\nread-only port = 8080\n");
 * final XiniDocument edited = XiniDocumentEditor.edit(document, editor -> {
 *     editor.setValue("server.port", 9090);
 *     editor.add("server.host", "example.org");
 *     editor.setComment("server.port", List.of("Port the server listens on."));
 * });
 * return edited.text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Paths and definition sites</h2>
 * Paths use the normalized dotted model syntax. A single-site operation selects the sole definition. Repeated
 * unconditional definitions select the one whose value counts: the last one, or the first one in an INI document of
 * the {@code windows} profile. A path with definitions in conditional branches is ambiguous until
 * {@link #atLine(int)} selects a source line. Removal deletes every selected definition. Keys added during one
 * callback become addressable only in a later {@code edit} call.
 *
 * <p>A path finds a name in every spelling that the INI profile of the document treats as the same name. An addition
 * that the document would read under another spelling is rejected.
 *
 * <h2>Values and secrets</h2>
 * {@link #setLiteral} accepts one complete literal at the document's current language level. {@link #setValue} and
 * {@link #add} accept model values and a small set of Java scalar carriers, preserve a compatible old literal style
 * when replacing, and otherwise choose a checked canonical spelling. A secret value is written only to the requested
 * source range. It never appears in an exception message or editor description.
 *
 * <p>Accepted carriers are {@code XiniValue}, {@code String}, {@code Boolean}, the boxed primitive number types,
 * {@code BigInteger}, {@code BigDecimal}, {@code Duration}, {@code Period}, {@code XiniQuantity},
 * {@code LocalDate}, {@code LocalTime}, {@code LocalDateTime} and {@code OffsetDateTime}. Lists and maps must be
 * wrapped as composite {@code XiniValue} instances. Additions reject quantities because a bare unit spelling would
 * load as text.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An editor and every line view are confined to the callback's thread. Calling one from another thread, after the
 * callback returns, or after it throws fails with {@link IllegalStateException}. Nested {@code edit} calls are
 * independent. The editor is not thread-safe.
 *
 * <h2>Performance</h2>
 * The first path operation builds one iterative index linear in the document tree. Applying a batch and reparsing are
 * linear in document size plus recorded operations. The cancellation overload checks all input-shaped walks at bounded
 * intervals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniDocument
 * @see CommentPolicy
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface XiniDocumentEditor {

    /**
     * Applies one callback of document edits without a cancellation request.
     *
     * <p>The same document instance is returned when the callback records no effective text change. An exception thrown
     * by the callback propagates unchanged and no result is produced. A source-shape refusal that needs the completed
     * batch, such as an in-line modifier range, is also thrown here after the callback returns.
     *
     * @param document parsed document to edit
     * @param edits callback confined to the calling thread and invocation
     * @return the original instance when unchanged, otherwise a reparsed edited document
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the document was cut by a frontend limit or the callback supplies an
     *                                  invalid edit argument or source shape
     * @throws IllegalStateException if recorded edits conflict or change structure outside their ranges
     */
    @NotNull
    @CheckReturnValue
    static XiniDocument edit(@NotNull final XiniDocument document,
                             @NotNull final Consumer<? super XiniDocumentEditor> edits) {
        return edit(document, edits, Cancellation.NONE);
    }

    /**
     * Applies one callback of document edits with cooperative cancellation.
     *
     * <p>The same document instance is returned when the callback records no effective text change. Cancellation,
     * callback exceptions and edit failures produce no document. A source-shape refusal that needs the completed
     * batch, such as an in-line modifier range, is also thrown here after the callback returns.
     *
     * @param document parsed document to edit
     * @param edits callback confined to the calling thread and invocation
     * @param cancellation cooperative cancellation token
     * @return the original instance when unchanged, otherwise a reparsed edited document
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the document was cut by a frontend limit or the callback supplies an
     *                                  invalid edit argument or source shape
     * @throws IllegalStateException if recorded edits conflict or change structure outside their ranges
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    static XiniDocument edit(@NotNull final XiniDocument document,
                             @NotNull final Consumer<? super XiniDocumentEditor> edits,
                             @NotNull final Cancellation cancellation) {
        return DocumentEditSession.edit(document, edits, cancellation);
    }

    /**
     * Replaces the selected entry's value with one complete source literal.
     *
     * @param path absolute key path
     * @param literal exact complete literal, with the empty string selecting an empty value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path, literal or selected entry cannot be edited
     * @throws IllegalStateException if the editor is unavailable or the site is scheduled for removal
     */
    void setLiteral(@NotNull final String path, @NotNull final String literal);

    /**
     * Replaces the selected entry's value with a checked spelling of a Java or model value.
     *
     * <p>A {@link de.splatgames.aether.xini.model.value.XiniQuantity} is accepted when the entry's own line is
     * annotated with the name of its type, as in {@code delay: Ticks = 60t}; a module qualifier and {@code ?} are
     * ignored. The editor has no model, so it compares the name only. A quantity for a line without such an annotation,
     * such as an override of an included key, is refused; use {@link #setLiteral(String, String)} there.
     *
     * @param path absolute key path
     * @param value supported Java scalar carrier or {@link de.splatgames.aether.xini.model.value.XiniValue}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path, value or selected entry cannot be represented or edited
     * @throws IllegalStateException if the editor is unavailable or the site is scheduled for removal
     */
    void setValue(@NotNull final String path, @NotNull final Object value);

    /**
     * Adds a new key to an unconditional section or appends a new section when needed.
     *
     * <p>The key is placed after the final direct entry of the last top-level unconditional matching section. Modifiers
     * are available only at XINI level; {@link XiniModifier#DEPRECATED} cannot be added because it needs an argument.
     *
     * @param path new absolute key path
     * @param value supported Java scalar carrier or model value
     * @param modifiers contextual modifiers, with repetitions collapsed
     * @throws NullPointerException if an argument or modifier is {@code null}
     * @throws IllegalArgumentException if the path already exists or cannot be represented at the document level
     * @throws IllegalStateException if the editor is unavailable, line-selected or already adds the path
     */
    void add(@NotNull final String path, @NotNull final Object value,
             @NotNull final XiniModifier... modifiers);

    /**
     * Removes every selected definition while applying one comment-retention policy.
     *
     * <p>An absent path is a no-op. Section headers and conditional directives remain. In a marker-less XINI document,
     * a line-one {@code #!} comment directly above the first entry belongs to that entry's attached comment block.
     *
     * @param path absolute key path
     * @param comments comments removed with each entry
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a selected entry does not own a complete line
     * @throws IllegalStateException if the editor is unavailable or a selected site has another pending operation
     */
    void remove(@NotNull final String path, @NotNull final CommentPolicy comments);

    /**
     * Replaces the directly attached comment block of the selected entry.
     *
     * <p>Each element is comment content without a prefix or line terminator. An empty list removes the block. The
     * first attached hash comment selects hash style; otherwise semicolon style is used. In a marker-less XINI
     * document, a line-one {@code #!} comment directly above the first entry is an attached hash comment.
     *
     * @param path absolute key path
     * @param lines comment contents in source order
     * @throws NullPointerException if an argument or line is {@code null}
     * @throws IllegalArgumentException if a line contains CR, LF or a character the document lexer rejects
     * @throws IllegalStateException if the editor is unavailable or the selected site is scheduled for removal
     */
    void setComment(@NotNull final String path, @NotNull final List<String> lines);

    /**
     * Adds a contextual modifier to the selected key definition.
     *
     * @param path absolute key path
     * @param modifier modifier without an argument list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException at INI level or for {@link XiniModifier#DEPRECATED}
     * @throws IllegalStateException if the editor is unavailable or the selected site is scheduled for removal
     */
    void addModifier(@NotNull final String path, @NotNull final XiniModifier modifier);

    /**
     * Removes every occurrence of a contextual modifier from the selected key definition.
     *
     * @param path absolute key path
     * @param modifier modifier to remove, including {@link XiniModifier#DEPRECATED}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException at INI level
     * @throws IllegalStateException if the editor is unavailable or the selected site is scheduled for removal
     */
    void removeModifier(@NotNull final String path, @NotNull final XiniModifier modifier);

    /**
     * Adds a contextual modifier to one selected section header.
     *
     * @param section absolute non-root section path
     * @param modifier modifier without an argument list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException at INI level, for the root, an absent or ambiguous header, or
     *                                  {@link XiniModifier#DEPRECATED}
     * @throws IllegalStateException if the editor is unavailable or the selected header is scheduled for removal
     */
    void addSectionModifier(@NotNull final String section, @NotNull final XiniModifier modifier);

    /**
     * Removes every occurrence of a contextual modifier from selected section headers.
     *
     * @param section absolute non-root section path
     * @param modifier modifier to remove, including {@link XiniModifier#DEPRECATED}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException at INI level or for the root or an absent header
     * @throws IllegalStateException if the editor is unavailable or a selected header is scheduled for removal
     */
    void removeSectionModifier(@NotNull final String section, @NotNull final XiniModifier modifier);

    /**
     * Returns a view that selects definitions on one one-based source line.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=editAtLine :
     * return XiniDocumentEditor.edit(document, editor ->
     *         editor.atLine(6).setLiteral("server.port", "9090"));
     * }
     * <!-- @formatter:on -->
     *
     * @param line one-based source line
     * @return a callback-confined view sharing the same pending edit batch
     * @throws IllegalArgumentException if {@code line} is less than one
     * @throws IllegalStateException if the editor is unavailable
     */
    @NotNull
    XiniDocumentEditor atLine(@Range(from = 1, to = Integer.MAX_VALUE) final int line);
}
