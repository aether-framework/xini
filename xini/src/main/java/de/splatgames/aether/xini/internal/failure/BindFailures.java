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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.diagnostic.XiniBindCodes;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Builds bounded, value-free diagnostics for record and codec binding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BindFailures {

    /**
     * Prevents construction of the static diagnostic factory.
     *
     * @throws AssertionError always
     */
    private BindFailures() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a class that is not a reachable record target.
     *
     * @param type requested class
     * @param why bounded value-free reason
     * @param lookupHelp whether caller-lookup help is useful
     * @return one unpositioned error
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic notBindable(@NotNull final Class<?> type, @NotNull final String why,
                                         final boolean lookupHelp) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(why, "why");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniBindCodes.NOT_BINDABLE,
                XiniBindCodes.NOT_BINDABLE.message(
                        Arg.type("type", Bounded.head(type.getName())), Arg.text("reason", Bounded.head(why))));
        return (lookupHelp
                ? builder.help("pass a lookup that can reach it: bind(type, MethodHandles.lookup())") : builder)
                .build();
    }

    /**
     * Reports a required component with no candidate key or section.
     *
     * @param section bound section path
     * @param component Java component name
     * @param record binary record name
     * @param candidates non-empty candidate names
     * @return one unpositioned error
     * @throws NullPointerException if an argument or candidate is {@code null}
     */
    @NotNull
    public static Diagnostic missing(@NotNull final XiniPath section, @NotNull final String component,
                                     @NotNull final String record, @NotNull final List<String> candidates) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(record, "record");
        Objects.requireNonNull(candidates, "candidates");
        final StringBuilder looked = new StringBuilder("looked for ");
        for (int index = 0; index < candidates.size(); index++) {
            final String candidate = Objects.requireNonNull(candidates.get(index), "candidate");
            if (index > 0) {
                looked.append(", ");
            }
            looked.append('`').append(Bounded.head(candidate)).append('`');
        }
        looked.append(section.isRoot() ? " at the top level" : " in section `"
                + Bounded.head(section.toString()) + '`');
        return Diagnostic.builder(XiniBindCodes.COMPONENT_MISSING,
                        XiniBindCodes.COMPONENT_MISSING.message(
                                Arg.code("component", Bounded.head(component)),
                                Arg.type("record", Bounded.head(record))))
                .note(Bounded.head(looked.toString()))
                .build();
    }

    /**
     * Reports two or more sites matching one component.
     *
     * <p>Each site is a {@link ResolvedEntry} when a key span exists or a {@link XiniPath} for a section-only site.
     *
     * @param sites at least two matching sites
     * @param component Java component name
     * @param record binary record name
     * @return one error with all available positions
     * @throws NullPointerException if an argument or site is {@code null}
     * @throws IllegalArgumentException if fewer than two sites are supplied or a site has another class
     */
    @NotNull
    public static Diagnostic ambiguous(@NotNull final List<?> sites, @NotNull final String component,
                                       @NotNull final String record) {
        Objects.requireNonNull(sites, "sites");
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(record, "record");
        if (sites.size() < 2) {
            throw new IllegalArgumentException("ambiguous binding requires at least two sites");
        }
        final String first = Bounded.head(path(sites.get(0)).toString());
        final String second = Bounded.head(path(sites.get(1)).toString());
        Diagnostic.Builder builder = Diagnostic.builder(XiniBindCodes.COMPONENT_AMBIGUOUS,
                XiniBindCodes.COMPONENT_AMBIGUOUS.message(
                        Arg.code("first", first), Arg.code("second", second),
                        Arg.code("component", Bounded.head(component)), Arg.type("record", Bounded.head(record))));
        boolean positioned = false;
        for (int index = 0; index < sites.size(); index++) {
            final Object site = Objects.requireNonNull(sites.get(index), "site");
            if (site instanceof final ResolvedEntry entry) {
                final Span span = entry.winner().declaration().keySpan();
                if (!positioned) {
                    builder = builder.primary(span, "matches `" + Bounded.head(component) + '`');
                    positioned = true;
                } else {
                    builder = builder.secondary(span, "also matches");
                }
            } else if (site instanceof final XiniPath section) {
                builder = builder.note("section `" + Bounded.head(section.toString()) + "` also matches");
            } else {
                throw new IllegalArgumentException("an ambiguous site must be a key or section path");
            }
        }
        return builder.build();
    }

    /**
     * Reports an unclaimed direct key or child section.
     *
     * @param name absolute unknown path
     * @param first first listed entry for the direct name, or {@code null} for a section-only name
     * @param keysBelow number of listed keys below a section
     * @param record binary record name
     * @param error whether the condition stays an error; {@code false} reports it as a warning
     * @param optionsGiven whether the caller passed options other than the defaults, so that the help can name the
     *                     option alone; otherwise it names the overload that takes options
     * @return one positioned or unpositioned diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code keysBelow} is negative
     */
    @NotNull
    public static Diagnostic unknown(@NotNull final XiniPath name, @Nullable final ResolvedEntry first,
                                     final int keysBelow, @NotNull final String record, final boolean error,
                                     final boolean optionsGiven) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(record, "record");
        if (keysBelow < 0) {
            throw new IllegalArgumentException("keysBelow must not be negative");
        }
        Diagnostic.Builder builder = Diagnostic.builder(XiniBindCodes.UNKNOWN_KEY,
                XiniBindCodes.UNKNOWN_KEY.message(
                        Arg.code("key", Bounded.head(name.toString())), Arg.type("record", Bounded.head(record))));
        if (first != null) {
            builder = builder.primary(first.winner().declaration().keySpan(), null);
        }
        if (keysBelow > 0) {
            builder = builder.note(keysBelow + " keys below `" + Bounded.head(name.toString()) + '`');
        }
        final Diagnostic result = builder.help(optionsGiven ? "remove it, or bind with ignoreUnknownKeys()"
                : "remove it, or use bind(path, type, BindOptions.defaults().ignoreUnknownKeys())").build();
        return error ? result : result.withSeverity(Severity.WARNING);
    }

    /**
     * Reports a component type with no binding strategy.
     *
     * @param component Java component name
     * @param record binary record name
     * @param typeName component type name
     * @return one unpositioned error
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic unsupported(@NotNull final String component, @NotNull final String record,
                                         @NotNull final String typeName) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(record, "record");
        Objects.requireNonNull(typeName, "typeName");
        return Diagnostic.builder(XiniBindCodes.COMPONENT_UNSUPPORTED,
                        XiniBindCodes.COMPONENT_UNSUPPORTED.message(
                                Arg.code("component", Bounded.head(component)),
                                Arg.type("record", Bounded.head(record)),
                                Arg.type("type", Bounded.head(typeName))))
                .help("register a codec with BindOptions.withCodec")
                .build();
    }

    /**
     * Reports a record of quantity shape at a quantity key whose type no loader registration names.
     *
     * @param component record component name
     * @param record owning record class name
     * @param typeName component type name
     * @param quantityType name of the key's quantity type
     * @param recordName simple name of the component's record class
     * @return one error with the registration to make
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic unregisteredQuantity(@NotNull final String component, @NotNull final String record,
                                                  @NotNull final String typeName,
                                                  @NotNull final String quantityType,
                                                  @NotNull final String recordName) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(record, "record");
        Objects.requireNonNull(typeName, "typeName");
        Objects.requireNonNull(quantityType, "quantityType");
        Objects.requireNonNull(recordName, "recordName");
        return Diagnostic.builder(XiniBindCodes.COMPONENT_UNSUPPORTED,
                        XiniBindCodes.COMPONENT_UNSUPPORTED.message(
                                Arg.code("component", Bounded.head(component)),
                                Arg.type("record", Bounded.head(record)),
                                Arg.type("type", Bounded.head(typeName))))
                .help("register `" + Bounded.head(recordName) + "` for the quantity type with "
                        + "`Xini.loader().quantity(\"" + Bounded.head(quantityType) + "\", " + Bounded.head(recordName)
                        + ".class)`")
                .build();
    }

    /**
     * Reports a codec or constructor rejection without quoting a value.
     *
     * @param at source position, or {@code null}
     * @param path affected absolute path
     * @param what fixed codec or constructor description
     * @param reason bounded value-free reason, or {@code null} when withheld
     * @return one error
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static Diagnostic rejected(@Nullable final Span at, @NotNull final XiniPath path,
                                      @NotNull final String what, @Nullable final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(what, "what");
        Diagnostic.Builder builder = Diagnostic.builder(XiniBindCodes.CODEC_REJECTED,
                XiniBindCodes.CODEC_REJECTED.message(
                        Arg.code("node", Bounded.head(path.toString())), Arg.text("what", Bounded.head(what))));
        if (at != null) {
            builder = builder.primary(at, null);
        }
        builder = reason == null
                ? builder.note("the reason is not shown because the value is secret")
                : builder.note("reason: " + Bounded.head(reason));
        return builder.build();
    }

    /**
     * Reports the fixed binding nesting limit.
     *
     * @param path section where the limit was reached
     * @param limit maximum supported depth
     * @return one unpositioned error
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    @NotNull
    public static Diagnostic tooDeep(@NotNull final XiniPath path, final int limit) {
        Objects.requireNonNull(path, "path");
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }
        return Diagnostic.builder(XiniBindCodes.TOO_DEEP,
                XiniBindCodes.TOO_DEEP.message(
                        Arg.code("path", Bounded.head(path.toString())), Arg.number("limit", limit))).build();
    }

    /**
     * Returns a supported ambiguous site's path.
     *
     * @param site resolved entry or section path
     * @return site path
     * @throws NullPointerException if {@code site} is {@code null}
     * @throws IllegalArgumentException if the site class is unsupported
     */
    @NotNull
    private static XiniPath path(@NotNull final Object site) {
        Objects.requireNonNull(site, "site");
        if (site instanceof final ResolvedEntry entry) {
            return entry.path();
        }
        if (site instanceof final XiniPath path) {
            return path;
        }
        throw new IllegalArgumentException("an ambiguous site must be a key or section path");
    }
}
