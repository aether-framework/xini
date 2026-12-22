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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.ResolvedSpan;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.internal.entry.TypeAnnotations;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Finds the diagnostics that keep their text in a load that may contain a secret.
 *
 * <p>The caller has made sure that every word like {@code secret} is a modifier the parser found and that the parser
 * had nothing to complain about. Then every secret is a complete entry. What is left to prove for one diagnostic is
 * that the text it quotes is no secret itself: the quoted name stands in front of a {@code =} with a value behind it,
 * and no secret stands in its section, above it or below it. In doubt there is no text.
 *
 * <h2>Thread safety</h2>
 * Stateless.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeptTypes {

    /**
     * Codes whose text can be shown.
     *
     * <p>{@code XINI1100} quotes one text, the type name at its position. The parser delimited every value of the load,
     * so the name is no part of a secret value, and the entry it belongs to has a value of its own. A code whose
     * message has a value, a text of the host or a name from another place can never be added.
     */
    @NotNull
    static final Set<DiagnosticCode> CODES = Set.of(XiniTypeCodes.UNKNOWN_TYPE);

    /**
     * Codes of a load that stopped before its end, or that hides a problem in a branch not taken.
     *
     * <p>Some belong to modules above this one, so they are written as text: problems in a branch not taken, size of a
     * script type, the budgets and the deadline of a script, a configuration that was busy for too long, a worker that
     * hit a limit, and the diagnostics left out of a report. An include that fails counts as well, see {@link
     * #isStopped(Diagnostic)}.
     */
    @NotNull
    private static final Set<String> STOPPED = Set.of("XINI1716", "XINI2300", "XINI3011", "XINI3012", "XINI3013",
            "XINI3014", "XINI3015", "XINI3016", "XINI3027", "XINI5010", "XINI6005");

    /**
     * Characters other than letters and digits with which a value starts that proves the type before it.
     */
    @NotNull
    private static final String VALUE_STARTS = "\"'[{+-.";

    /**
     * Number of diagnostics between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents instances.
     */
    private KeptTypes() {
    }

    /**
     * Finds the diagnostics that keep their text.
     *
     * @param graph source graph of the load
     * @param evaluator evaluator that owns the model of the load
     * @param key key of the load
     * @param diagnostics every diagnostic of the load
     * @param places gives the position to report for that of a name
     * @param cancellation cooperative cancellation token
     * @return what is shown of each, by its own position
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Map<Span, SecretJudge.Shown> of(@NotNull final XiniSourceGraph graph,
                                           @NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                           @NotNull final DiagnosticList diagnostics,
                                           @NotNull final UnaryOperator<Span> places,
                                           @NotNull final Cancellation cancellation) {
        final Map<Span, Diagnostic> candidates = candidates(diagnostics, cancellation);
        if (candidates.isEmpty() || !graph.isComplete()) {
            return Map.of();
        }
        final SecretSections secrets = new SecretSections();
        final Map<Span, Declaration> declarations = new HashMap<>();
        final Map<SourceId, XiniDocument> documents = new HashMap<>();
        for (final XiniDocument document : graph.documents()) {
            cancellation.checkCancelled();
            final ResourceId resource = document.unit().resource();
            final FileEntries entries = resource == null ? null
                    : evaluator.get(XiniModelQueries.FILE_ENTRIES, new FileKey(key, resource));
            final FileView view = document.view();
            if (entries == null || view == null || !entries.maskedRangesComplete() || entries.isTruncated()) {
                return Map.of();
            }
            documents.put(document.unit().id(), document);
            secrets.add(entries);
            if (!secrets.addFunctions(ItemWalk.steps(view,
                    evaluator.get(XiniModelQueries.ACTIVE_ITEMS, new FileKey(key, resource)), cancellation), entries)) {
                return Map.of();
            }
            for (final List<Declaration> list : SecretSections.declarations(entries)) {
                for (final Declaration declaration : list) {
                    if (declaration.typeSpan() != null && candidates.containsKey(declaration.typeSpan())) {
                        declarations.put(declaration.typeSpan(), declaration);
                    }
                }
            }
        }
        final Map<Span, SecretJudge.Shown> result = new HashMap<>();
        for (final Map.Entry<Span, Declaration> found : declarations.entrySet()) {
            cancellation.checkCancelled();
            final Span name = found.getKey();
            final XiniDocument document = documents.get(name.unit());
            final ResolvedSpan resolved = Provenance.resolve(name, graph.sources());
            if (document == null || resolved.relocated() || !resolved.expansionFrames().isEmpty()
                    || secrets.isNear(found.getValue().path())) {
                continue;
            }
            final SecretJudge.Shown shown = shown(document, found.getValue(), name, candidates.get(name),
                    places.apply(name));
            if (shown != null) {
                result.put(name, shown);
            }
        }
        return Map.copyOf(result);
    }

    /**
     * Collects the diagnostics whose code can keep its text.
     *
     * @param diagnostics every diagnostic of the load
     * @param cancellation cooperative cancellation token
     * @return those with one position by that position, or nothing when the load stopped at a limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Map<Span, Diagnostic> candidates(@NotNull final DiagnosticList diagnostics,
                                                    @NotNull final Cancellation cancellation) {
        final Map<Span, Diagnostic> result = new HashMap<>();
        int count = 0;
        for (final Diagnostic diagnostic : diagnostics) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final DiagnosticCode code = diagnostic.code();
            if (code == null || isStopped(diagnostic)) {
                return Map.of();
            }
            if (CODES.contains(code) && diagnostic.labels().size() == 1) {
                result.put(diagnostic.labels().getFirst().span(), diagnostic);
            }
        }
        return result;
    }

    /**
     * Returns whether a diagnostic tells that a part of the load is not known.
     *
     * <p>A file that an include did not bring in can have a secret in any section.
     *
     * @param diagnostic a diagnostic with a code
     * @return whether no message of the load can keep its text
     */
    private static boolean isStopped(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = Objects.requireNonNull(diagnostic.code(), "code");
        return STOPPED.contains(code.id())
                || code instanceof XiniIncludeCodes && diagnostic.severity() == Severity.ERROR;
    }

    /**
     * Builds what is shown of one diagnostic.
     *
     * @param document file of the diagnostic
     * @param declaration entry with the type
     * @param name position of the type name
     * @param source diagnostic
     * @param place position to report
     * @return its message, help and masked line, or {@code null} when the entry is not complete or the message quotes
     *         anything but the name
     */
    @Nullable
    @SuppressWarnings("CheckReturnValue")
    private static SecretJudge.Shown shown(@NotNull final XiniDocument document, @NotNull final Declaration declaration,
                                           @NotNull final Span name, @NotNull final Diagnostic source,
                                           @NotNull final Span place) {
        final String text = document.unit().text().asString();
        final LineMap lines = document.unit().text().lines();
        final int line = lines.lineOf(name.start());
        final int end = lines.lineContentEnd(line);
        final SyntaxNode root = document.syntax().root();
        final SyntaxToken first = root.tokenAtOffset(name.start()).preferRight();
        final SyntaxNode entry = first == null ? null : EntryHead.entry(first);
        final Span value = declaration.valueSpan();
        if (entry == null || name.end() > end || value == null || value.isEmpty() || value.end() > end
                || !hasContent(text, value)
                || !isAssigned(first, text, value.start())) {
            return null;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNKNOWN_TYPE,
                Message.text(XiniTypeCodes.UNKNOWN_TYPE.message(
                        Arg.type("name", text.substring(name.start(), name.end()))).toPlainString()))
                .primary(place, null);
        for (final Note note : source.notes()) {
            final String help = note.message().toPlainString();
            if (TypeAnnotations.isLibraryHelp(help)) {
                builder.help(help);
            }
        }
        final Diagnostic diagnostic = builder.build().withSeverity(source.severity());
        final MaskedLine masked = MaskedLine.of(text, root, lines.lineStart(line), end, entry, name);
        return masked == null || !diagnostic.message().toPlainString().equals(source.message().toPlainString()) ? null
                : new SecretJudge.Shown(diagnostic, true, masked);
    }

    /**
     * Returns whether a value certainly has content of its own.
     *
     * <p>A secret behind a {@code :} can end with {@code =} or have a comment, so an empty value, a second {@code =}
     * and a text like a comment do not prove that the name before it is a type.
     *
     * @param text text of the file
     * @param value position of the value, on one line
     * @return whether it starts like a literal, a list or a table and has a letter or a digit
     */
    private static boolean hasContent(@NotNull final String text, @NotNull final Span value) {
        final int first = text.codePointAt(value.start());
        return (Character.isLetterOrDigit(first) || VALUE_STARTS.indexOf(first) >= 0)
                && text.substring(value.start(), value.end()).codePoints().anyMatch(Character::isLetterOrDigit);
    }

    /**
     * Returns whether a {@code =} with a blank before it follows a type name.
     *
     * @param first first token of the name
     * @param text text of the file
     * @param end start of the value
     * @return whether nothing but the name and the {@code =} stands in front of the value
     */
    private static boolean isAssigned(@NotNull final SyntaxToken first, @NotNull final String text, final int end) {
        SyntaxToken token = first;
        while (token != null && EntryHead.isTypeName(token)) {
            token = token.nextToken();
        }
        if (token == null || !token.kind().equals(XiniKind.EQUALS.kind()) || token.range().end() > end) {
            return false;
        }
        final char before = text.charAt(token.range().start() - 1);
        return before == ' ' || before == '\t';
    }
}
