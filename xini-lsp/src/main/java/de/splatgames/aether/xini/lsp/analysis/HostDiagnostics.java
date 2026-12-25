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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Rebuilds diagnostics of the XINI model on the host's source map.
 *
 * <p>The host locates only spans of its own units, so every label is translated through
 * {@link XiniEditorLoad#hostSpan(Span)}. A translated diagnostic keeps its code, severity, message and tags. A
 * secondary label that cannot be translated is dropped. When the anchor cannot be translated the diagnostic loses all
 * labels: a diagnostic with labels needs a primary one, and the host places a locationless diagnostic at the start of
 * the requested file. Notes keep their kind and message and keep only their translated labels.
 *
 * <p>The client gets a message as text, in which a name or a value stands between backquotes. For a client that asks
 * for it, a backquote inside one is followed by {@link #JOINER}, so that the client can tell it from the one at the
 * end. No other client gets that character, because it would be copied along with the message.
 *
 * <p>A note that names an include above the file of the anchor is dropped: a check of that file alone does not have it,
 * and the host shows a mistake once only when both checks say the same about it. An include between other files keeps
 * its note, also when the including file is what causes the mistake. A mistake about the includes of the load as a
 * whole, such as a cycle or includes nested too deeply, keeps every note: the chain is what it is about.
 *
 * <p>A suggestion is kept when {@link XiniEditorLoad#hostSuggestion(Suggestion)} finds the exact place of each of its
 * edits, and dropped as a whole otherwise. {@link XiniQuickFixes} decides which quick fix it becomes. Trace frames and
 * the payload are dropped, because a payload would travel to the client as protocol data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostDiagnostics {

    /**
     * The mistakes that the chain of includes causes, which therefore name all of it.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Set<DiagnosticCode> ABOUT_THE_CHAIN = Set.of(XiniIncludeCodes.INCLUDE_CYCLE,
            XiniIncludeCodes.INCLUDE_TOO_DEEP, XiniIncludeCodes.TOO_MANY_FILES, XiniIncludeCodes.LOAD_TOO_LARGE,
            XiniIncludeCodes.TOO_MANY_INCLUDE_REQUESTS);

    /**
     * The character behind a backquote that is part of a name or a value: a word joiner, which has no width.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String JOINER = "\u2060";

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private HostDiagnostics() {
        throw new AssertionError("no instances");
    }

    /**
     * Translates one model diagnostic to the host's source map.
     *
     * @param diagnostic diagnostic of the load
     * @param load load whose source map the diagnostic's spans name
     * @param marks whether the client asks for a mark behind a backquote inside a name or a value
     * @return an equivalent diagnostic whose labels name host units
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Diagnostic translate(@NotNull final Diagnostic diagnostic,
                                @NotNull final XiniEditorLoad load,
                                final boolean marks) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(load, "load");
        final Message text = marked(diagnostic.message(), marks);
        final Diagnostic.Builder builder = Diagnostic.builder(diagnostic.severity(), text)
                .code(diagnostic.code());
        final Span anchor = diagnostic.anchorSpan();
        if (anchor != null && load.hostSpan(anchor) != null) {
            for (final Label label : diagnostic.labels()) {
                final Label translated = translate(label, load, marks);
                if (translated != null) {
                    Objects.requireNonNull(builder.label(translated), "builder");
                }
            }
        }
        final List<Span> above = anchor == null || ABOUT_THE_CHAIN.contains(diagnostic.code())
                ? List.of() : includesAbove(anchor, load);
        for (final Note note : diagnostic.notes()) {
            if (note.isLocated() && note.labels().stream().allMatch(label -> above.contains(label.span()))) {
                continue;
            }
            final List<Label> labels = new ArrayList<>(note.labels().size());
            for (final Label label : note.labels()) {
                final Label translated = translate(label, load, marks);
                if (translated != null) {
                    labels.add(translated);
                }
            }
            final Message message = marked(note.message(), marks);
            Objects.requireNonNull(builder.child(Note.of(note.kind(), message, labels)), "builder");
        }
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            final Suggestion translated = load.hostSuggestion(suggestion);
            if (translated != null) {
                Objects.requireNonNull(builder.suggest(translated), "builder");
            }
        }
        for (final DiagnosticTag tag : diagnostic.tags()) {
            Objects.requireNonNull(builder.tag(tag), "builder");
        }
        return builder.build();
    }

    /**
     * Returns the include directives through which the load entered the file of a span, from that file up to the root.
     *
     * @param span a span of the load's source map
     * @param load the load
     * @return the directives, none for the root and for a span of no loaded file
     * @since 0.2.0
     */
    @NotNull
    private static List<Span> includesAbove(@NotNull final Span span, @NotNull final XiniEditorLoad load) {
        final XiniSourceGraph graph = load.graph();
        final List<Span> directives = new ArrayList<>();
        for (final XiniDocument document : graph.documents()) {
            final XiniFileImage image = document.image();
            if (image != null && document.unit().id().equals(span.unit())) {
                IncludeEdgeInfo edge = graph.enteredBy(image.resource());
                while (edge != null) {
                    directives.add(edge.directive());
                    edge = graph.enteredBy(edge.includer());
                }
                break;
            }
        }
        return directives;
    }

    /**
     * Translates one label, keeping its message and style.
     *
     * @param label label of the load's source map
     * @param load load that translates spans
     * @param marks whether the client asks for the marks
     * @return the label on a host unit, or {@code null} when its span cannot be translated
     */
    @Nullable
    private static Label translate(@NotNull final Label label,
                                   @NotNull final XiniEditorLoad load,
                                   final boolean marks) {
        final Span span = load.hostSpan(label.span());
        final Message message = label.message();
        return span == null ? null : new Label(span, message == null ? null : marked(message, marks),
                label.style());
    }

    /**
     * Marks the backquotes inside the names and values of a message.
     *
     * @param message message of the load
     * @param marks whether the client asks for the marks
     * @return the message with {@link #JOINER} behind each of them, or the message itself when there is none or the
     *         client does not ask
     * @since 0.2.0
     */
    @NotNull
    private static Message marked(@NotNull final Message message, final boolean marks) {
        if (!marks || !(message instanceof final Message.Formatted formatted)
                || formatted.args().stream().noneMatch(HostDiagnostics::holdsBackquote)) {
            return message;
        }
        return new Message.Formatted(formatted.template(), formatted.args().stream().map(argument ->
                holdsBackquote(argument) ? new Arg(argument.name(), argument.value().replace("`", "`" + JOINER),
                        argument.kind()) : argument).toList());
    }

    /**
     * Returns the value of a part of a translated message as the load wrote it.
     *
     * @param argument the part
     * @param marks whether the message was translated with the marks; without them the character is one of the value
     * @return its value without the marks of the translation
     * @since 0.2.0
     */
    @NotNull
    static String written(@NotNull final Arg argument, final boolean marks) {
        return marks && holdsBackquote(argument) ? argument.value().replace("`" + JOINER, "`") : argument.value();
    }

    /**
     * Reports whether a part of a message stands between backquotes and has one inside.
     *
     * @param argument the part
     * @return whether its backquotes need a mark
     * @since 0.2.0
     */
    private static boolean holdsBackquote(@NotNull final Arg argument) {
        return switch (argument.kind()) {
            case CODE, SYMBOL, TYPE, KEYWORD -> argument.value().contains("`");
            case TEXT, PATH, NUMBER -> false;
        };
    }
}
