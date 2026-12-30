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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.diagnostic.XiniBindCodes;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.ReadResults;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.failure.SchemaFailures;
import de.splatgames.aether.xini.internal.read.SectionListing;
import de.splatgames.aether.xini.internal.render.ReportPolicy;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Runs deterministic, bounded typed-schema checks over one immutable facade view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SchemaCheck {

    /**
     * Maximum missing keys for which a suggestion is computed.
     */
    private static final int MAX_MISSING_SUGGESTIONS = 128;

    /**
     * Maximum unknown keys for which a suggestion is computed.
     */
    private static final int MAX_UNKNOWN_SUGGESTIONS = 128;

    /**
     * Maximum declared paths considered for an unknown-key suggestion.
     */
    private static final int MAX_KEY_CANDIDATES = 4_096;

    /**
     * Poll interval for input-proportional loops.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private SchemaCheck() {
        throw new AssertionError("no instances");
    }

    /**
     * Validates one view and converts diagnostics to the public result form.
     *
     * @param view facade-created read view
     * @param schema schema to apply
     * @param handling unknown-key policy
     * @return success with warnings or captured schema binding failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a resolved key path is too long
     */
    @NotNull
    public static XiniResult<XiniSection> validate(@NotNull final ReadView view, @NotNull final XiniSchema schema,
                                            @NotNull final UnknownKeys handling) {
        Objects.requireNonNull(view, "view");
        return validate(view, view, schema, handling);
    }

    /**
     * Validates one view while returning a facade wrapper that represents the same section.
     *
     * @param view underlying facade read view
     * @param success section value returned when validation has no errors
     * @param schema schema to apply
     * @param handling unknown-key policy
     * @return success with warnings or captured schema binding failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a resolved key path is too long
     */
    @NotNull
    public static XiniResult<XiniSection> validate(@NotNull final ReadView view, @NotNull final XiniSection success,
                                            @NotNull final XiniSchema schema,
                                            @NotNull final UnknownKeys handling) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(success, "success");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(handling, "handling");
        final PublishedState state = view.state();
        final List<Diagnostic> found = diagnostics(view, state, schema, handling, Cancellation.NONE);
        final DiagnosticList policy = ReportPolicy.apply(found);
        if (policy.hasErrors()) {
            return ReadResults.failed(Exceptions.bind(Failure.of(policy, state.plan()), null));
        }
        final List<ShownDiagnostic> shown = state.plan().show(policy);
        return ReadResults.success(success, DiagnosticView.views(shown), state.plan());
    }

    /**
     * Produces schema diagnostics without applying facade report limits.
     *
     * @param view facade-created read view
     * @param schema schema to apply
     * @param handling unknown-key policy
     * @param cancellation cooperative cancellation token
     * @return diagnostics in declaration order followed by snapshot order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a resolved key path is too long
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<Diagnostic> diagnostics(@NotNull final ReadView view, @NotNull final XiniSchema schema,
                                        @NotNull final UnknownKeys handling,
                                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(handling, "handling");
        Objects.requireNonNull(cancellation, "cancellation");
        return diagnostics(view, view.state(), schema, handling, cancellation);
    }

    /**
     * Produces schema diagnostics against one state captured by an enclosing facade operation.
     *
     * @param view facade-created read view
     * @param state captured immutable state
     * @param schema schema to apply
     * @param handling unknown-key policy
     * @param cancellation cooperative cancellation token
     * @return diagnostics in declaration order followed by snapshot order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a resolved key path is too long
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ReadView view, @NotNull final PublishedState state,
                                                @NotNull final XiniSchema schema,
                                                @NotNull final UnknownKeys handling,
                                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(handling, "handling");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Diagnostic> result = new ArrayList<>();
        final Set<XiniPath> declared = new HashSet<>();
        final Set<XiniPath> sectionClaims = new HashSet<>();
        final Map<XiniPath, SectionDeclaration> sections =
                SchemaFailures.firstSectionDeclarations(state.snapshot(), cancellation);
        int missingSuggestions = 0;
        final List<XiniKey<?>> keys = schema.keys();
        for (int index = 0; index < keys.size(); index++) {
            if (index % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final XiniKey<?> key = keys.get(index);
            final XiniPath absolute = view.base().resolve(key.path());
            declared.add(absolute);
            final CodecReads.Decoded decoded = CodecReads.decode(state, absolute, key.codec());
            if (decoded.readSection()) {
                sectionClaims.add(absolute);
            }
            if (decoded instanceof CodecReads.Decoded.Absent) {
                if (key.isRequired()) {
                    final String suggestion;
                    if (missingSuggestions < MAX_MISSING_SUGGESTIONS) {
                        suggestion = AccessFailures.suggestion(state.snapshot(), absolute);
                        missingSuggestions++;
                    } else {
                        suggestion = null;
                    }
                    result.add(SchemaFailures.missing(
                            state.snapshot(), absolute, key.description(), suggestion, sections));
                }
            } else if (decoded instanceof CodecReads.Decoded.Value value) {
                checkValue(result, key, absolute, value);
            } else if (decoded instanceof CodecReads.Decoded.Failed failed) {
                appendFailure(result, state, absolute, failed.failure());
            }
        }
        if (handling != UnknownKeys.ALLOW) {
            appendUnknown(result, view, state, schema, handling, declared, sectionClaims, cancellation);
        }
        return List.copyOf(result);
    }

    /**
     * Runs one key's constraints without exposing application exception text.
     *
     * @param result diagnostic destination
     * @param key typed declaration
     * @param absolute absolute declared path
     * @param decoded decoded value and provenance
     */
    @SuppressWarnings("unchecked")
    private static void checkValue(@NotNull final List<Diagnostic> result, @NotNull final XiniKey<?> key,
                                   @NotNull final XiniPath absolute,
                                   @NotNull final CodecReads.Decoded.Value decoded) {
        final XiniKey<Object> typed = (XiniKey<Object>) key;
        final String violation;
        try {
            violation = typed.violation(decoded.value());
        } catch (final RuntimeException exception) {
            final Diagnostic diagnostic = SchemaFailures.violated(decoded.entry(), absolute, "pass its checks",
                    shownValue(decoded.value(), decoded.secret()), decoded.secret());
            result.add(diagnostic.toBuilder().note(
                    "the check threw " + SchemaFailures.exceptionName(exception)).build());
            return;
        }
        if (violation != null) {
            result.add(SchemaFailures.violated(decoded.entry(), absolute, violation,
                    shownValue(decoded.value(), decoded.secret()), decoded.secret()));
        }
    }

    /**
     * Translates or retains diagnostics from one failed codec invocation.
     *
     * @param result diagnostic destination
     * @param state captured operation state
     * @param path absolute declared path
     * @param failure captured codec failure
     */
    private static void appendFailure(@NotNull final List<Diagnostic> result,
                                      @NotNull final PublishedState state,
                                      @NotNull final XiniPath path, @NotNull final XiniException failure) {
        if (Exceptions.plan(failure) != state.plan()) {
            final Diagnostic source = Diagnostic.builder(Severity.ERROR, Message.text("codec failure"))
                    .note("the codec raised a configuration failure").build();
            result.add(SchemaFailures.wrongType(source, path, "a value its codec accepts"));
            return;
        }
        final List<Diagnostic> diagnostics = sources(failure);
        if (diagnostics.size() == 1 && isTypeFault(diagnostics.getFirst())
                && failure instanceof final XiniTypeException typed) {
            result.add(SchemaFailures.wrongType(diagnostics.getFirst(), path, typed.expected()));
        } else if (diagnostics.size() == 1 && diagnostics.getFirst().code() == XiniBindCodes.CODEC_REJECTED) {
            result.add(SchemaFailures.wrongType(
                    diagnostics.getFirst(), path, "a value its codec accepts"));
        } else {
            result.addAll(diagnostics);
        }
    }

    /**
     * Extracts live framework diagnostics retained by one facade exception.
     *
     * @param failure local facade exception
     * @return source diagnostics in report order
     */
    @NotNull
    private static List<Diagnostic> sources(@NotNull final XiniException failure) {
        final List<Diagnostic> result = new ArrayList<>();
        for (final XiniDiagnostic diagnostic : failure.diagnostics()) {
            if (diagnostic instanceof final DiagnosticView view) {
                final ShownDiagnostic shown = view.shown();
                if (shown != null) {
                    result.add(shown.source());
                }
            }
        }
        return result;
    }

    /**
     * Reports whether one diagnostic is an access-layer type fault eligible for schema re-coding.
     *
     * @param diagnostic candidate diagnostic
     * @return whether its identifier is one of the four type access codes
     */
    private static boolean isTypeFault(@NotNull final Diagnostic diagnostic) {
        if (diagnostic.code() == null) {
            return false;
        }
        return switch (diagnostic.code().id()) {
            case "XINI5001", "XINI5002", "XINI5003", "XINI5007" -> true;
            default -> false;
        };
    }

    /**
     * Appends unknown-key diagnostics with bounded candidate matching.
     *
     * @param result diagnostic destination
     * @param view owning view
     * @param state captured operation state
     * @param schema applied schema
     * @param handling unknown-key policy
     * @param declared absolute declared paths
     * @param sectionClaims declared paths whose codecs read sections
     * @param cancellation cooperative cancellation token
     */
    private static void appendUnknown(@NotNull final List<Diagnostic> result, @NotNull final ReadView view,
                                      @NotNull final PublishedState state, @NotNull final XiniSchema schema,
                                      @NotNull final UnknownKeys handling, @NotNull final Set<XiniPath> declared,
                                      @NotNull final Set<XiniPath> sectionClaims,
                                      @NotNull final Cancellation cancellation) {
        final Set<XiniPath> open = new HashSet<>();
        for (int index = 0; index < schema.openPrefixes().size(); index++) {
            if (index % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            open.add(view.base().resolve(schema.openPrefixes().get(index)));
        }
        final List<String> candidates = new ArrayList<>(Math.min(MAX_KEY_CANDIDATES, schema.keys().size()));
        for (int index = 0; index < schema.keys().size() && index < MAX_KEY_CANDIDATES; index++) {
            if (index % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            candidates.add(view.base().resolve(schema.keys().get(index).path()).toString());
        }
        final SectionListing listing = SectionListing.of(state, view.base());
        int suggestions = 0;
        for (int index = 0; index < listing.reads().size(); index++) {
            if (index % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (!inScope(schema.scopePrefixes(), listing.relativePaths().get(index))) {
                continue;
            }
            final XiniPath path = view.base().resolve(listing.relativePaths().get(index));
            if (claimed(path, view.base(), declared, sectionClaims, open)) {
                continue;
            }
            final String suggestion;
            if (suggestions < MAX_UNKNOWN_SUGGESTIONS) {
                suggestion = EditDistance.bestMatch(path.toString(), candidates);
                suggestions++;
            } else {
                suggestion = null;
            }
            final ResolvedEntry entry = Objects.requireNonNull(listing.reads().get(index).entry(), "listed entry");
            result.add(SchemaFailures.unknown(entry, path, suggestion, handling == UnknownKeys.ERROR));
        }
    }

    /**
     * Reports whether a relative path lies strictly below one scope prefix; a schema without a scope checks every path.
     *
     * @param scope scope prefixes, empty for none
     * @param path relative listed path
     * @return whether the path is checked
     * @since 0.2.0
     */
    private static boolean inScope(@NotNull final List<XiniPath> scope, @NotNull final XiniPath path) {
        if (scope.isEmpty()) {
            return true;
        }
        for (final XiniPath prefix : scope) {
            if (path.length() > prefix.length() && path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests one listed path against exact declarations and proper ancestor claims.
     *
     * @param path absolute listed path
     * @param base absolute validation base
     * @param declared exact key declarations
     * @param sectionClaims declared paths whose codecs read sections
     * @param open open absolute prefixes
     * @return whether the path is claimed
     */
    private static boolean claimed(@NotNull final XiniPath path, @NotNull final XiniPath base,
                                   @NotNull final Set<XiniPath> declared,
                                   @NotNull final Set<XiniPath> sectionClaims,
                                   @NotNull final Set<XiniPath> open) {
        if (declared.contains(path)) {
            return true;
        }
        XiniPath ancestor = path.parent();
        while (ancestor != null && ancestor.length() >= base.length()) {
            if (sectionClaims.contains(ancestor) || open.contains(ancestor)) {
                return true;
            }
            ancestor = ancestor.parent();
        }
        return false;
    }

    /**
     * Restricts a decoded value to the short scalar forms permitted in diagnostics.
     *
     * @param value decoded value
     * @param secret whether the source node is secret-tainted
     * @return short scalar text, or {@code null}
     */
    @Nullable
    public static String shownValue(@NotNull final Object value, final boolean secret) {
        if (secret || !(value instanceof Boolean || value instanceof Integer || value instanceof Long
                || value instanceof Float || value instanceof Double || value instanceof BigInteger
                || value instanceof BigDecimal)) {
            return null;
        }
        final String text = String.valueOf(value);
        return text.length() <= 64 ? text : null;
    }
}
