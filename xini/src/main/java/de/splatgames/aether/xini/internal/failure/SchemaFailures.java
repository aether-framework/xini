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

package de.splatgames.aether.xini.internal.failure;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.diagnostic.XiniSchemaCodes;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Builds bounded, value-free diagnostics for typed schema validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SchemaFailures {

    /**
     * Poll interval while searching source-proportional declaration lists.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the static diagnostic factory.
     *
     * @throws AssertionError always
     */
    private SchemaFailures() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a required key missing from a resolved snapshot.
     *
     * @param snapshot resolved snapshot
     * @param path absolute missing key path
     * @param description key description, or {@code null}
     * @param suggestion similar absolute key, or {@code null}
     * @return one positioned or unpositioned error
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static Diagnostic missing(@NotNull final XiniResolvedSnapshot snapshot,
                                     @NotNull final XiniPath path,
                                     @Nullable final String description,
                                     @Nullable final String suggestion) {
        return missing(snapshot, path, description, suggestion, Cancellation.NONE);
    }

    /**
     * Reports a required key while cooperating with a loader cancellation token.
     *
     * @param snapshot resolved snapshot
     * @param path absolute missing key path
     * @param description key description, or {@code null}
     * @param suggestion similar absolute key, or {@code null}
     * @param cancellation cooperative cancellation token
     * @return one positioned or unpositioned error
     * @throws NullPointerException if a required argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Diagnostic missing(@NotNull final XiniResolvedSnapshot snapshot,
                                     @NotNull final XiniPath path,
                                     @Nullable final String description,
                                     @Nullable final String suggestion,
                                     @NotNull final Cancellation cancellation) {
        return missing(snapshot, path, description, suggestion, firstSectionDeclarations(snapshot, cancellation));
    }

    /**
     * Indexes each section path to its first source declaration.
     *
     * @param snapshot resolved snapshot
     * @param cancellation cooperative cancellation token
     * @return immutable first-declaration index
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Map<XiniPath, SectionDeclaration> firstSectionDeclarations(
            @NotNull final XiniResolvedSnapshot snapshot, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(cancellation, "cancellation");
        final Map<XiniPath, SectionDeclaration> result = new HashMap<>();
        for (int index = 0; index < snapshot.sectionDeclarations().size(); index++) {
            if (index % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final SectionDeclaration declaration = snapshot.sectionDeclarations().get(index);
            result.putIfAbsent(declaration.path(), declaration);
        }
        return Map.copyOf(result);
    }

    /**
     * Reports a required key using an already-indexed set of section declarations.
     *
     * @param snapshot resolved snapshot
     * @param path absolute missing key path
     * @param description key description, or {@code null}
     * @param suggestion similar absolute key, or {@code null}
     * @param sections first source declaration by section path
     * @return one positioned or unpositioned error
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static Diagnostic missing(@NotNull final XiniResolvedSnapshot snapshot,
                                     @NotNull final XiniPath path,
                                     @Nullable final String description,
                                     @Nullable final String suggestion,
                                     @NotNull final Map<XiniPath, SectionDeclaration> sections) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(sections, "sections");
        Diagnostic.Builder builder = Diagnostic.builder(XiniSchemaCodes.KEY_MISSING,
                XiniSchemaCodes.KEY_MISSING.message(Arg.code("key", Bounded.head(path.toString()))));
        final XiniPath parent = Objects.requireNonNull(path.parent(), "missing key parent");
        final SectionDeclaration section = nearestSection(sections, parent);
        if (section != null) {
            builder = builder.primary(section.pathSpan(), '`' + Bounded.head(path.last())
                    + "` is not defined in this section");
        } else if (!parent.isRoot() && !snapshot.hasSection(parent)) {
            builder = builder.note("no section `" + Bounded.head(parent.toString()) + "` exists");
        }
        if (description != null) {
            builder = builder.note('`' + Bounded.head(path.toString()) + "`: " + Bounded.head(description));
        }
        if (suggestion != null) {
            builder = builder.help("a key with a similar name exists: `" + Bounded.head(suggestion) + '`');
        }
        return builder.build();
    }

    /**
     * Returns a non-empty class name for a failed application check.
     *
     * @param exception application exception
     * @return simple class name, or binary name for an anonymous class
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    public static String exceptionName(@NotNull final RuntimeException exception) {
        Objects.requireNonNull(exception, "exception");
        final String simpleName = exception.getClass().getSimpleName();
        return simpleName.isEmpty() ? exception.getClass().getName() : simpleName;
    }

    /**
     * Re-codes a safe access or codec diagnostic as a schema type error while retaining its children.
     *
     * @param original source diagnostic carrying safe positions and children
     * @param path absolute declared key path
     * @param expected expected type description
     * @return one schema type error
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic wrongType(@NotNull final Diagnostic original, @NotNull final XiniPath path,
                                       @NotNull final String expected) {
        Objects.requireNonNull(original, "original");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(expected, "expected");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniSchemaCodes.WRONG_TYPE,
                XiniSchemaCodes.WRONG_TYPE.message(
                        Arg.code("key", Bounded.head(path.toString())), Arg.text("expected", Bounded.head(expected))));
        for (final var label : original.labels()) {
            final Diagnostic.Builder _ = builder.label(label);
        }
        for (final var note : original.notes()) {
            final Diagnostic.Builder _ = builder.child(note);
        }
        for (final var suggestion : original.suggestions()) {
            final Diagnostic.Builder _ = builder.suggest(suggestion);
        }
        return builder.build();
    }

    /**
     * Reports a decoded value rejected by an application constraint.
     *
     * @param entry resolved value entry, or {@code null} for a section node
     * @param path absolute declared key path
     * @param rule bounded constraint description
     * @param shownValue pre-restricted non-secret scalar text, or {@code null}
     * @param secret whether the node is secret-tainted
     * @return one schema constraint error
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static Diagnostic violated(@Nullable final ResolvedEntry entry, @NotNull final XiniPath path,
                                      @NotNull final String rule, @Nullable final String shownValue,
                                      final boolean secret) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(rule, "rule");
        Diagnostic.Builder builder = Diagnostic.builder(XiniSchemaCodes.CONSTRAINT_VIOLATED,
                XiniSchemaCodes.CONSTRAINT_VIOLATED.message(
                        Arg.code("key", Bounded.head(path.toString())), Arg.text("rule", Bounded.head(rule))));
        final Span span = span(entry);
        if (span != null) {
            builder = builder.primary(span, shownValue == null ? null : "this is " + Bounded.head(shownValue));
        }
        if (secret) {
            builder = builder.note("the value is not shown because it is secret");
        }
        return builder.build();
    }

    /**
     * Reports an entry that no declaration or open prefix claims.
     *
     * @param entry unknown resolved entry
     * @param path absolute unknown path
     * @param suggestion similar declared path, or {@code null}
     * @param error whether to promote the declared warning to an error
     * @return one positioned warning or error
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static Diagnostic unknown(@NotNull final ResolvedEntry entry, @NotNull final XiniPath path,
                                     @Nullable final String suggestion, final boolean error) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(path, "path");
        Diagnostic.Builder builder = Diagnostic.builder(XiniSchemaCodes.UNKNOWN_KEY,
                XiniSchemaCodes.UNKNOWN_KEY.message(Arg.code("key", Bounded.head(path.toString()))))
                .primary(entry.winner().declaration().keySpan(), "not declared by the application");
        builder = suggestion == null
                ? builder.help("remove it, or declare it in the schema")
                : builder.help("a key with a similar name exists: `" + Bounded.head(suggestion) + '`');
        final Diagnostic diagnostic = builder.build();
        return error ? diagnostic.withSeverity(Severity.ERROR) : diagnostic;
    }

    /**
     * Finds the first declaration for the nearest declared section ancestor.
     *
     * @param sections first source declaration by section path
     * @param desired desired parent path
     * @return nearest declaration, or {@code null}
     */
    @Nullable
    private static SectionDeclaration nearestSection(@NotNull final Map<XiniPath, SectionDeclaration> sections,
                                                      @NotNull final XiniPath desired) {
        XiniPath candidate = desired;
        while (candidate != null) {
            final SectionDeclaration declaration = sections.get(candidate);
            if (declaration != null) {
                return declaration;
            }
            candidate = candidate.parent();
        }
        return null;
    }

    /**
     * Returns a value or key span for an existing entry.
     *
     * @param entry resolved entry, or {@code null}
     * @return best source span, or {@code null}
     */
    @Nullable
    private static Span span(@Nullable final ResolvedEntry entry) {
        if (entry == null) {
            return null;
        }
        final Span value = entry.winner().declaration().valueSpan();
        return value == null ? entry.winner().declaration().keySpan() : value;
    }
}
