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

package de.splatgames.aether.xini.model.internal.quantity;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LocalKeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Warns about a unit literal of a quantity type that stands on a key without a declared type.
 *
 * <p>An untyped value is never a quantity: {@code delay = 40t} is the text {@code 40t} even when the file declares a
 * quantity type with a unit {@code t}. The lint changes no value; it points at the likely missing annotation. Only
 * the quantity types the file can name count: its own declarations and the {@code pub} declarations of the named
 * files it includes. A value that is quoted, computed, or a symbol reference is never inspected. A secret value is
 * not inspected either where messages mask secrets, and there a secret path is skipped even when only another file
 * marks it secret, because the warning alone would disclose that the value is a unit literal. A {@code local} entry
 * shares neither the secrecy nor the type of a public key of its path.
 *
 * <p>The pass is linear in the entries of one file. Candidate types are found through an index by unit name, so a
 * value is evaluated only against types that declare its first unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class UntypedUnitLints {

    /**
     * Number of entries between two cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the static pass.
     */
    private UntypedUnitLints() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks the active entries of one file.
     *
     * <p>INI-level files and files that can name no quantity type cost one query and report nothing.
     *
     * @param context active query context
     * @param file file to check
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static void check(@NotNull final QueryContext context, @NotNull final FileKey file) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(file, "file");
        final NameableQuantities nameable = context.get(ModelQueries.NAMEABLE_QUANTITIES, file);
        final List<NameableQuantities.Candidate> candidates = nameable.candidates();
        if (candidates.isEmpty()) {
            return;
        }
        final Map<String, List<NameableQuantities.Candidate>> byUnit = new HashMap<>();
        for (final NameableQuantities.Candidate candidate : candidates) {
            final XiniType type = Objects.requireNonNull(candidate.declaration().type(), "candidate type");
            for (final XiniUnit unit : type.units()) {
                byUnit.computeIfAbsent(unit.name(), name -> new ArrayList<>()).add(candidate);
            }
        }
        final Diagnostics diagnostics = context.diagnostics();
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, file);
        final Map<String, UnitLiterals> evaluators = new HashMap<>();
        XiniResolvedSnapshot snapshot = null;
        int inspected = 0;
        int reports = 0;
        final boolean masksSecrets = MessageMasking.masks(context, file.load());
        for (final Declaration declaration : entries.declarations()) {
            if ((inspected++ % CANCELLATION_INTERVAL) == 0) {
                context.checkCancelled();
            }
            final String text = bareUnitShapedText(declaration, entries, masksSecrets);
            if (text == null) {
                continue;
            }
            final UnitLiteralShape shape = UnitLiteralShape.split(text);
            final List<NameableQuantities.Candidate> named = shape == null ? null : byUnit.get(shape.unit(0));
            if (named == null) {
                continue;
            }
            final List<String> matches = new ArrayList<>(2);
            for (final NameableQuantities.Candidate candidate : named) {
                if (matches.size() == 2) {
                    break;
                }
                if (isUnitLiteralOf(candidate, text, evaluators)) {
                    matches.add(candidate.written());
                }
            }
            if (matches.isEmpty()) {
                continue;
            }
            final Span span = Objects.requireNonNull(declaration.valueSpan(), "valueSpan");
            if (!diagnostics.isEnabled(XiniValueCodes.UNTYPED_UNIT_LITERAL, span)) {
                continue;
            }
            if (snapshot == null) {
                snapshot = context.get(XiniModelQueries.SNAPSHOT, file.load());
            }
            final boolean local = declaration.effectiveModifiers().contains(XiniModifier.LOCAL);
            final ResolvedEntry resolved = local ? null : snapshot.find(declaration.path());
            if (masksSecrets && resolved != null && resolved.isSecret()) {
                continue;
            }
            final DeclaredType declared = local
                    ? context.get(XiniModelQueries.LOCAL_DECLARED_TYPE, new LocalKeyRef(file, declaration.path()))
                    : context.get(XiniModelQueries.DECLARED_TYPE, new KeyRef(file.load(), declaration.path()));
            if (declared.status() != DeclaredType.Status.UNDECLARED) {
                continue;
            }
            if (reports == ModelProviders.MAX_FORWARDED) {
                ModelReports.limit(diagnostics, span, file.resource().displayName(), ModelProviders.MAX_FORWARDED,
                        "diagnostics", null);
                reports++;
                continue;
            }
            if (reports > ModelProviders.MAX_FORWARDED) {
                continue;
            }
            reports++;
            report(diagnostics, declaration, text, matches, span);
        }
    }

    /**
     * Returns the text of an unquoted, public, typed-by-nothing value that is worth testing, or {@code null}.
     *
     * @param declaration active declaration
     * @param entries entries of the declaring file
     * @param masksSecrets whether messages mask secrets, which excludes a secret declaration
     * @return the bare text, or {@code null} when the declaration is excluded
     */
    @Nullable
    private static String bareUnitShapedText(@NotNull final Declaration declaration,
                                             @NotNull final FileEntries entries,
                                             final boolean masksSecrets) {
        if (declaration.hasTypeAnnotation() || !declaration.hasValue() || declaration.valueSpan() == null
                || masksSecrets && declaration.isSecret() || entries.symbolReference(declaration) != null) {
            return null;
        }
        final XiniValue declared = Objects.requireNonNull(declaration.value(), "value");
        final XiniValue value = declared instanceof final XiniValue.Secret secret
                ? SecretPayloads.reveal(secret) : declared;
        if (!LiteralClassifier.isBareText(value)) {
            return null;
        }
        return ((XiniValue.Text) value).value();
    }

    /**
     * Tests whether text is a unit literal of a candidate by grammar.
     *
     * <p>A literal that is not a whole number of base units, or is out of range, still counts: the annotation would
     * report exactly that, and the lint's task is to point at the missing annotation.
     *
     * @param candidate quantity type the file can name
     * @param text bare value text
     * @param evaluators evaluators created so far by written name
     * @return whether the text is a unit literal of the candidate
     */
    private static boolean isUnitLiteralOf(@NotNull final NameableQuantities.Candidate candidate,
                                           @NotNull final String text,
                                           @NotNull final Map<String, UnitLiterals> evaluators) {
        final QuantityDeclaration declaration = candidate.declaration();
        final UnitLiterals evaluator = evaluators.computeIfAbsent(candidate.written(),
                name -> UnitLiterals.of(Objects.requireNonNull(declaration.type(), "candidate type")));
        return switch (evaluator.evaluate(text).outcome()) {
            case VALUE, NOT_WHOLE, OUT_OF_RANGE -> true;
            default -> false;
        };
    }

    /**
     * Emits one lint report.
     *
     * @param diagnostics active collector
     * @param declaration offending declaration
     * @param text value text
     * @param matches written names of the matching types, one or two
     * @param span value span
     */
    @SuppressWarnings("CheckReturnValue")
    private static void report(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration,
                               @NotNull final String text, @NotNull final List<String> matches,
                               @NotNull final Span span) {
        final String written = matches.getFirst();
        final String key = ModelReports.bounded(declaration.path().toString());
        final Diagnostic.Builder builder = Diagnostic.builder(XiniValueCodes.UNTYPED_UNIT_LITERAL,
                        XiniValueCodes.UNTYPED_UNIT_LITERAL.message(
                                Arg.code("text", ModelReports.bounded(text)),
                                Arg.type("type", ModelReports.bounded(written)),
                                Arg.code("key", key)))
                .primary(span, null)
                .child(ModelReports.note(NoteKind.HELP, "declare {entry}", Arg.code("entry",
                        ModelReports.bounded(declaration.path().last()) + ": " + ModelReports.bounded(written))));
        if (matches.size() > 1) {
            builder.note("also a unit literal of `" + ModelReports.bounded(matches.get(1)) + "`");
        }
        diagnostics.emit(builder.build());
    }
}
