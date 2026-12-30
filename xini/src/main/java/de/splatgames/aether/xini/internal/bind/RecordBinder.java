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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.ReadResults;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.BindFailures;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.read.SectionListing;
import de.splatgames.aether.xini.internal.read.TypedReads;
import de.splatgames.aether.xini.internal.script.ComputedReads;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Binds immutable record trees while collecting every independent problem.
 *
 * <p>Only record descent is recursive, and it stops before depth {@value #MAX_DEPTH}. Collection reads and unknown-key
 * analysis are iterative over already bounded model state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RecordBinder {

    /**
     * Maximum simultaneously active record or built-in record-codec levels.
     */
    static final int MAX_DEPTH = 64;

    /**
     * Marker stored in argument slots whose component failed.
     */
    @NotNull
    private static final Object FAILED = new Object();

    /**
     * Tracks the current codec nesting level on each binding thread.
     *
     * <p>A codec may start another facade bind through a section view, so the dynamic nesting level cannot live only
     * in one session. The value is installed only while application codec code runs and removed before it returns.
     */
    @NotNull
    private static final ThreadLocal<Integer> CODEC_DEPTH = new ThreadLocal<>();

    /**
     * Prevents construction of the static binder.
     *
     * @throws AssertionError always
     */
    private RecordBinder() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs one throwing record bind.
     *
     * @param <T> record type
     * @param view section to bind
     * @param type exact record class
     * @param options immutable binding options
     * @return bound record
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniBindException if one or more binding errors occur
     */
    @NotNull
    public static <T extends Record> T bind(@NotNull final ReadView view, @NotNull final Class<T> type,
                                     @NotNull final BindOptions options) {
        final XiniResult<T> result = tryBind(view, type, options);
        return result.valueOrThrow();
    }

    /**
     * Runs one non-throwing record bind whose success may retain warnings.
     *
     * @param <T> record type
     * @param view section to bind
     * @param type exact record class
     * @param options immutable binding options
     * @return success or captured binding exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static <T extends Record> XiniResult<T> tryBind(@NotNull final ReadView view, @NotNull final Class<T> type,
                                                    @NotNull final BindOptions options) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(options, "options");
        final BindSession session = new BindSession(view.state(), view.root(), options);
        final BindOutcome outcome = bindNested(session, view.base(), type, options, activeCodecDepth());
        if (!outcome.succeeded() || session.policyDiagnostics().hasErrors()) {
            return ReadResults.failed(failure(session, type));
        }
        return ReadResults.success(type.cast(outcome.value()), DiagnosticView.views(session.warnings()),
                view.state().plan());
    }

    /**
     * Binds a record codec node in a fresh diagnostic session.
     *
     * <p>A codec can catch a documented {@link XiniBindException}, and nodes can outlive the binding that created
     * them. A fresh session therefore isolates a rejected nested record until an enclosing codec elects to merge its
     * failure. The active codec depth carries across facade re-entry so recursive codecs retain the same bound.
     *
     * @param owner session that created the node
     * @param section absolute section path represented by the node
     * @param type record candidate class
     * @param options effective record access options
     * @param minimumDepth node-local minimum nesting depth
     * @return bound record value
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniBindException if the nested record cannot bind
     */
    @NotNull
    static Object bindNode(@NotNull final BindSession owner, @NotNull final XiniPath section,
                           @NotNull final Class<?> type, @NotNull final BindOptions options, final int minimumDepth) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(options, "options");
        final BindSession nested = new BindSession(owner.state(), owner.root(), options);
        final BindOutcome outcome = bindNested(nested, section, type, options,
                Math.max(activeCodecDepth(), minimumDepth));
        if (!outcome.succeeded() || nested.policyDiagnostics().hasErrors()) {
            throw failure(nested, type);
        }
        if (hasActiveCodec()) {
            owner.mergeWarnings(nested);
        }
        return outcome.value();
    }

    /**
     * Creates the facade failure for one session after its nested or top-level bind failed.
     *
     * @param session session holding one or more errors
     * @param type requested record candidate
     * @return exception carrying every retained error
     */
    @NotNull
    private static XiniBindException failure(@NotNull final BindSession session, @NotNull final Class<?> type) {
        final XiniBindException failure = Exceptions.bind(session.failure(), type);
        final Throwable cause = session.cause();
        if (cause != null) {
            failure.initCause(cause);
        }
        return failure;
    }

    /**
     * Binds one nested record frame into an active diagnostic session.
     *
     * @param session active session
     * @param section absolute section path
     * @param type exact candidate class
     * @param options effective options
     * @param depth current zero-based nesting depth
     * @return success or failure marker
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static BindOutcome bindNested(@NotNull final BindSession session, @NotNull final XiniPath section,
                                  @NotNull final Class<?> type, @NotNull final BindOptions options, final int depth) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(options, "options");
        if (depth == MAX_DEPTH) {
            session.report(BindFailures.tooDeep(section, MAX_DEPTH));
            return BindOutcome.failed();
        }
        final int mark = session.mark();
        final RecordShape shape = session.shape(type, options);
        if (!shape.bindable()) {
            session.report(BindFailures.notBindable(type,
                    Objects.requireNonNull(shape.problem(), "problem"), type.isRecord()));
            return BindOutcome.failed();
        }
        final List<ComponentShape> components = shape.components();
        final Object[] arguments = new Object[components.size()];
        final Set<String> claimed = new LinkedHashSet<>();
        boolean secret = false;
        for (int index = 0; index < components.size(); index++) {
            final ComponentShape component = components.get(index);
            final Selection selection = select(session, section, component, options, claimed);
            if (selection.missing()) {
                if (component.optional()) {
                    arguments[index] = Optional.empty();
                } else {
                    session.report(BindFailures.missing(section, component.name(), type.getName(),
                            RelaxedNames.candidates(component.name(), options.relaxedNames())));
                    arguments[index] = FAILED;
                }
                continue;
            }
            if (selection.ambiguous()) {
                session.report(BindFailures.ambiguous(selection.sites(), component.name(), type.getName()));
                arguments[index] = FAILED;
                secret |= selection.secret();
                continue;
            }
            final XiniPath path = Objects.requireNonNull(selection.path(), "selected path");
            if (component.optional() && isComputedNone(session, path)) {
                arguments[index] = Optional.empty();
                continue;
            }
            final ComponentValue read = readComponent(
                    session, section, path, component, shape, options, depth, selection.secret());
            secret |= read.secret();
            arguments[index] = read.succeeded()
                    ? component.optional() ? Optional.of(read.value()) : read.value() : FAILED;
        }
        reportUnknown(session, section, type.getName(), claimed, options);
        if (session.hasErrorsSince(mark) || failed(arguments)) {
            return BindOutcome.failed();
        }
        try {
            final Object value = shape.constructor().invokeWithArguments(List.of(arguments));
            return BindOutcome.success(Objects.requireNonNull(value, "record constructor returned null"), secret);
        } catch (final Error failure) {
            throw failure;
        } catch (final Throwable failure) {
            final String reason = secret ? null : reason(failure);
            session.report(BindFailures.rejected(null, section,
                    "the constructor of " + type.getName() + " refused it", reason));
            if (!secret) {
                session.cause(failure);
            }
            return BindOutcome.failed();
        }
    }

    /**
     * Selects zero, one or several relaxed-name candidates and claims every present spelling.
     *
     * @param session active session
     * @param section bound section
     * @param component component metadata
     * @param options effective options
     * @param claimed direct names claimed by all components
     * @return immutable selection
     */
    @NotNull
    private static Selection select(@NotNull final BindSession session, @NotNull final XiniPath section,
                                    @NotNull final ComponentShape component, @NotNull final BindOptions options,
                                    @NotNull final Set<String> claimed) {
        final List<XiniPath> paths = new ArrayList<>();
        final List<Object> sites = new ArrayList<>();
        boolean secret = false;
        for (final String candidate : RelaxedNames.candidates(component.name(), options.relaxedNames())) {
            final XiniPath path;
            try {
                path = section.child(candidate);
            } catch (final IllegalArgumentException failure) {
                continue;
            }
            final EntryRead read = session.state().read(path);
            final boolean present = read.kind() != EntryRead.Kind.ABSENT
                    || session.state().hasSection(path)
                    || SectionListing.hasListedEntry(session.state(), path);
            if (present) {
                claimed.add(path.last());
                paths.add(path);
                final ResolvedEntry entry = read.entry();
                sites.add(entry == null || read.kind() == EntryRead.Kind.ABSENT ? path : entry);
                secret |= (entry != null && entry.isSecret())
                        || (read.kind() == EntryRead.Kind.VALUE && read.value() instanceof XiniValue.Secret);
            }
        }
        return new Selection(paths, sites, secret);
    }

    /**
     * Reads one uniquely selected component according to its resolved strategy.
     *
     * @param session active session
     * @param section owning record section
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param options effective options
     * @param depth current depth
     * @param selectedSecret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue readComponent(@NotNull final BindSession session,
                                                @NotNull final XiniPath section,
                                                @NotNull final XiniPath path,
                                                @NotNull final ComponentShape component,
                                                @NotNull final RecordShape shape,
                                                @NotNull final BindOptions options,
                                                final int depth, final boolean selectedSecret) {
        return switch (component.kind()) {
            case SCALAR -> scalar(session, section, path, component, shape, options.relaxesEnums(), selectedSecret);
            case LIST -> list(session, section, path, component, shape, options.relaxesEnums(), selectedSecret);
            case MAP -> map(session, section, path, component, shape, options, selectedSecret);
            case MAP_OF_RECORDS -> mapOfRecords(
                    session, path, component, shape, options, depth, selectedSecret);
            case RECORD -> record(session, path, component, shape, options, depth, selectedSecret);
            case SECTION -> section(session, path, component, shape, selectedSecret);
            case VALUE -> value(session, section, path, component, shape, selectedSecret);
            case CODEC -> codec(session, path, component, depth, selectedSecret || secretBelow(session, path));
            case UNSUPPORTED -> {
                session.report(BindFailures.unsupported(component.name(), shape.type().getName(),
                        component.typeName()));
                yield ComponentValue.failed(selectedSecret);
            }
        };
    }

    /**
     * Reads one scalar component.
     *
     * @param session active session
     * @param section owning record section
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param relaxedEnums whether an enum spelling may follow the lenient rule
     * @param secret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ComponentValue scalar(@NotNull final BindSession session, @NotNull final XiniPath section,
                                         @NotNull final XiniPath path, @NotNull final ComponentShape component,
                                         @NotNull final RecordShape shape, final boolean relaxedEnums,
                                         final boolean secret) {
        final EntryRead read = evaluated(session, section, session.state().read(path), operation(component, shape));
        if (read == null) {
            return ComponentValue.failed(secret);
        }
        final ReadOutcome<?> outcome = scalarRead(read, target(component), relaxedEnums);
        return outcome(session, section, path, component, shape, read, outcome, secret || isSecret(read));
    }

    /**
     * Converts one scalar the way a typed getter does, with the two widenings binding adds.
     *
     * <p>Both apply only after the strict conversion failed, so no conversion that succeeds strictly changes its
     * result: an enum spelling is retried with the lenient rule when the options relax enums, and a {@code size}
     * value read for a {@code long} is retried as {@code getSize} reads it, in bytes. Every {@code size} fits a
     * {@code long}, since a larger one does not load.
     *
     * @param read located read
     * @param target Java target of the component
     * @param relaxedEnums whether an enum spelling may follow the lenient rule
     * @return conversion outcome
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ReadOutcome<?> scalarRead(@NotNull final EntryRead read, @NotNull final JavaTarget target,
                                             final boolean relaxedEnums) {
        final ReadOutcome<?> strict = TypedReads.read(read, target, TypedReads.Shape.SCALAR, false);
        if (relaxedEnums && isEnumMiss(strict, target)) {
            return TypedReads.read(read, target, TypedReads.Shape.SCALAR, true);
        }
        if (target == JavaTarget.LONG && strict instanceof ReadOutcome.Fault<?> && holdsSize(read)) {
            return TypedReads.read(read, JavaTarget.SIZE, TypedReads.Shape.SCALAR, false);
        }
        return strict;
    }

    /**
     * Converts a list the way {@code getList} does, with the widenings of {@link #scalarRead}.
     *
     * @param read located read
     * @param target Java target of the elements
     * @param relaxedEnums whether an enum spelling may follow the lenient rule
     * @return conversion outcome
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ReadOutcome<?> listRead(@NotNull final EntryRead read, @NotNull final JavaTarget target,
                                           final boolean relaxedEnums) {
        final ReadOutcome<?> strict = TypedReads.list(read, target, false);
        if (relaxedEnums && isEnumMiss(strict, target)) {
            return TypedReads.list(read, target, true);
        }
        if (target == JavaTarget.LONG && strict instanceof ReadOutcome.Fault<?> && holdsSize(read)) {
            return TypedReads.list(read, JavaTarget.SIZE, false);
        }
        return strict;
    }

    /**
     * Converts a map value the way {@code getMap} does, with the widenings of {@link #scalarRead}.
     *
     * @param read located read
     * @param target Java target of the values
     * @param relaxedEnums whether an enum spelling may follow the lenient rule
     * @return conversion outcome
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ReadOutcome<?> mapRead(@NotNull final EntryRead read, @NotNull final JavaTarget target,
                                          final boolean relaxedEnums) {
        final ReadOutcome<?> strict = TypedReads.map(read, target, false);
        if (relaxedEnums && isEnumMiss(strict, target)) {
            return TypedReads.map(read, target, true);
        }
        if (target == JavaTarget.LONG && strict instanceof ReadOutcome.Fault<?> && holdsSize(read)) {
            return TypedReads.map(read, JavaTarget.SIZE, false);
        }
        return strict;
    }

    /**
     * Reports whether a strict conversion failed only because the text names no enum constant exactly.
     *
     * @param outcome strict outcome
     * @param target Java target
     * @return whether the lenient enum rule may still match
     * @since 0.2.0
     */
    private static boolean isEnumMiss(@NotNull final ReadOutcome<?> outcome, @NotNull final JavaTarget<?> target) {
        return target.type().isEnum() && outcome instanceof final ReadOutcome.Fault<?> fault
                && fault.code() == XiniAccessCodes.ENUM_CONSTANT_UNKNOWN;
    }

    /**
     * Reports whether a read holds a {@code size}, alone, as every element of a list or as every value of a map.
     *
     * <p>Only a value whose type is {@code size} widens to {@code long}; text, numbers and other quantities keep
     * their strict outcome.
     *
     * @param read located read
     * @return whether the value is made of sizes
     * @since 0.2.0
     */
    private static boolean holdsSize(@NotNull final EntryRead read) {
        if (read.kind() == EntryRead.Kind.ABSENT) {
            return false;
        }
        final XiniValue value = revealed(TypedReads.value(read));
        if (value instanceof final XiniValue.ListValue list) {
            return !list.elements().isEmpty()
                    && list.elements().stream().allMatch(element -> revealed(element) instanceof XiniValue.Size);
        }
        if (value instanceof final XiniValue.MapValue map) {
            return !map.entries().isEmpty()
                    && map.entries().values().stream().allMatch(entry -> revealed(entry) instanceof XiniValue.Size);
        }
        return value instanceof XiniValue.Size;
    }

    /**
     * Takes the payload out of a secret wrapper for a type test; the payload never leaves the binder.
     *
     * @param value stored value
     * @return the payload of a secret, else the value
     * @since 0.2.0
     */
    @NotNull
    private static XiniValue revealed(@NotNull final XiniValue value) {
        return value instanceof final XiniValue.Secret secret ? SecretValues.reveal(secret) : value;
    }

    /**
     * Reads one scalar list component.
     *
     * @param session active session
     * @param section owning record section
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param relaxedEnums whether an enum spelling may follow the lenient rule
     * @param secret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ComponentValue list(@NotNull final BindSession session, @NotNull final XiniPath section,
                                       @NotNull final XiniPath path, @NotNull final ComponentShape component,
                                       @NotNull final RecordShape shape, final boolean relaxedEnums,
                                       final boolean secret) {
        final EntryRead read = evaluated(session, section, session.state().read(path), operation(component, shape));
        if (read == null) {
            return ComponentValue.failed(secret);
        }
        final ReadOutcome<?> outcome = listRead(read, target(component), relaxedEnums);
        return outcome(session, section, path, component, shape, read, outcome, secret || isSecret(read));
    }

    /**
     * Reads one scalar map value or a section's own scalar keys.
     *
     * @param session active session
     * @param section owning record section
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param options effective options
     * @param selectedSecret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ComponentValue map(@NotNull final BindSession session, @NotNull final XiniPath section,
                                      @NotNull final XiniPath path, @NotNull final ComponentShape component,
                                      @NotNull final RecordShape shape, @NotNull final BindOptions options,
                                      final boolean selectedSecret) {
        final int mark = session.mark();
        final EntryRead read = evaluated(session, section, session.state().read(path), operation(component, shape));
        if (read == null) {
            return ComponentValue.failed(selectedSecret);
        }
        if (read.kind() != EntryRead.Kind.ABSENT || read.isComputedNone()) {
            final ReadOutcome<?> converted = mapRead(read, target(component), options.relaxesEnums());
            return outcome(session, section, path, component, shape, read, converted,
                    selectedSecret || isSecret(read));
        }
        if (!session.state().hasSection(path) && !SectionListing.hasListedEntry(session.state(), path)) {
            session.report(AccessFailures.missingKeyDiagnostic(session.state(), section, path,
                    operation(component, shape), false, null));
            return ComponentValue.failed(selectedSecret);
        }
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        final SectionListing listing = SectionListing.of(session.state(), path);
        boolean secret = selectedSecret;
        final Set<String> own = new LinkedHashSet<>();
        for (int index = 0; index < listing.relativePaths().size(); index++) {
            final XiniPath relative = listing.relativePaths().get(index);
            if (relative.length() != 1) {
                continue;
            }
            own.add(relative.last());
            final boolean ownSecret = listing.reads().get(index).entry() != null
                    && Objects.requireNonNull(listing.reads().get(index).entry(), "entry").isSecret();
            final EntryRead ownRead = evaluated(session, section, listing.reads().get(index),
                    operation(component, shape));
            if (ownRead == null) {
                secret |= ownSecret;
                continue;
            }
            if (ownRead.isComputedNone()) {
                continue;
            }
            final ReadOutcome<?> converted = scalarRead(ownRead, target(component), options.relaxesEnums());
            final XiniPath ownPath = path.child(relative.last());
            final ComponentValue value = outcome(
                    session, section, ownPath, component, shape, ownRead, converted, ownSecret || isSecret(ownRead));
            secret |= value.secret();
            if (value.succeeded()) {
                result.put(relative.last(), value.value());
            }
        }
        reportMapUnknown(session, path, shape.type().getName(), own, options);
        return session.hasErrorsSince(mark)
                ? ComponentValue.failed(secret) : ComponentValue.success(Collections.unmodifiableMap(result), secret);
    }

    /**
     * Binds every direct child section as one map record value.
     *
     * @param session active session
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param options effective options
     * @param depth current nesting depth
     * @param selectedSecret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue mapOfRecords(@NotNull final BindSession session, @NotNull final XiniPath path,
                                               @NotNull final ComponentShape component,
                                               @NotNull final RecordShape shape,
                                               @NotNull final BindOptions options, final int depth,
                                               final boolean selectedSecret) {
        if (!session.state().hasSection(path) && !SectionListing.hasListedEntry(session.state(), path)) {
            session.report(AccessFailures.missingSectionDiagnostic(
                    session.state(), path.parent() == null ? XiniPath.root() : path.parent(), path,
                    operation(component, shape)));
            return ComponentValue.failed(selectedSecret);
        }
        final int mark = session.mark();
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        boolean secret = selectedSecret;
        final Class<?> nested = Objects.requireNonNull(component.nested(), "nested record");
        final Set<String> childNames = new LinkedHashSet<>();
        for (final XiniPath child : session.state().childSections(path)) {
            childNames.add(child.last());
            final BindOutcome bound = bindNested(session, child, nested, options, depth + 1);
            secret |= bound.secret();
            if (bound.succeeded()) {
                result.put(child.last(), bound.value());
            }
        }
        reportMapUnknown(session, path, shape.type().getName(), childNames, options);
        return session.hasErrorsSince(mark)
                ? ComponentValue.failed(secret) : ComponentValue.success(Collections.unmodifiableMap(result), secret);
    }

    /**
     * Binds one nested record section.
     *
     * @param session active session
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param options effective options
     * @param depth current nesting depth
     * @param selectedSecret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue record(@NotNull final BindSession session, @NotNull final XiniPath path,
                                         @NotNull final ComponentShape component, @NotNull final RecordShape shape,
                                         @NotNull final BindOptions options, final int depth,
                                         final boolean selectedSecret) {
        if (!session.state().hasSection(path) && !SectionListing.hasListedEntry(session.state(), path)) {
            final String quantityType = quantityTypeAt(session, path);
            if (quantityType != null && QuantityRecord.fits(component.raw())) {
                session.report(BindFailures.unregisteredQuantity(component.name(), shape.type().getName(),
                        component.typeName(), quantityType, component.raw().getSimpleName()));
                return ComponentValue.failed(selectedSecret);
            }
            session.report(AccessFailures.missingSectionDiagnostic(
                    session.state(), path.parent() == null ? XiniPath.root() : path.parent(), path,
                    operation(component, shape)));
            return ComponentValue.failed(selectedSecret);
        }
        final BindOutcome nested = bindNested(session, path, component.raw(), options, depth + 1);
        return nested.succeeded()
                ? ComponentValue.success(nested.value(), selectedSecret || nested.secret())
                : ComponentValue.failed(selectedSecret || nested.secret());
    }

    /**
     * Returns the name of the quantity type of the value at a path; a type name is no view of a secret value.
     *
     * @param session active session
     * @param path selected absolute path
     * @return type name, or {@code null} when the path holds no quantity
     */
    @Nullable
    private static String quantityTypeAt(@NotNull final BindSession session, @NotNull final XiniPath path) {
        final EntryRead read = session.state().read(path);
        if (read.kind() != EntryRead.Kind.VALUE) {
            return null;
        }
        XiniValue value = Objects.requireNonNull(read.value(), "value");
        if (value instanceof final XiniValue.Secret secret) {
            value = SecretValues.reveal(secret);
        }
        return value instanceof final XiniValue.Quantity quantity ? quantity.value().type().name() : null;
    }

    /**
     * Returns one section facade component.
     *
     * @param session active session
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param selectedSecret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue section(@NotNull final BindSession session, @NotNull final XiniPath path,
                                          @NotNull final ComponentShape component, @NotNull final RecordShape shape,
                                          final boolean selectedSecret) {
        if (!session.state().hasSection(path) && !SectionListing.hasListedEntry(session.state(), path)) {
            session.report(AccessFailures.missingSectionDiagnostic(
                    session.state(), path.parent() == null ? XiniPath.root() : path.parent(), path,
                    operation(component, shape)));
            return ComponentValue.failed(selectedSecret);
        }
        return ComponentValue.success(session.root().view(path), selectedSecret || secretBelow(session, path));
    }

    /**
     * Returns one untyped model value without revealing secrets.
     *
     * @param session active session
     * @param section owning record section
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param secret whether the selected entry is secret
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue value(@NotNull final BindSession session, @NotNull final XiniPath section,
                                        @NotNull final XiniPath path, @NotNull final ComponentShape component,
                                        @NotNull final RecordShape shape, final boolean secret) {
        final EntryRead read = evaluated(session, section, session.state().read(path), operation(component, shape));
        if (read == null) {
            return ComponentValue.failed(secret);
        }
        if (read.kind() == EntryRead.Kind.VALUE) {
            return ComponentValue.success(TypedReads.value(read), secret || isSecret(read));
        }
        if (read.isComputedNone()) {
            session.report(AccessFailures.computedNoneDiagnostic(
                    session.state(), section, path, operation(component, shape)));
        } else if (read.kind() == EntryRead.Kind.COMPUTED) {
            session.report(AccessFailures.scriptDeniedDiagnostic(
                    session.state(), section, path, operation(component, shape)));
        } else {
            session.report(AccessFailures.missingKeyDiagnostic(
                    session.state(), section, path, operation(component, shape), read.isSection(), null));
        }
        return ComponentValue.failed(secret);
    }

    /**
     * Decodes one component through an explicit codec.
     *
     * @param session active session
     * @param path selected absolute path
     * @param component resolved component
     * @param depth current nesting depth
     * @param secret whether the codec node is secret-tainted
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue codec(@NotNull final BindSession session, @NotNull final XiniPath path,
                                        @NotNull final ComponentShape component, final int depth,
                                        final boolean secret) {
        final XiniCodec<?> codec = Objects.requireNonNull(component.codec(), "codec");
        final Integer previousDepth = enterCodecDepth(depth + 1);
        try {
            final Object decoded = codec.decode(new NodeView(session, path, depth));
            if (decoded == null) {
                session.report(BindFailures.rejected(span(session, path), path,
                        "the codec refused it", secret ? null : "the codec returned no value"));
                return ComponentValue.failed(secret);
            }
            return ComponentValue.success(decoded, secret);
        } catch (final XiniDecodeException failure) {
            session.report(BindFailures.rejected(span(session, path), path,
                    "the codec refused it", secret ? null : failure.reason()));
            if (!secret) {
                session.cause(failure);
            }
            return ComponentValue.failed(secret);
        } catch (final XiniException failure) {
            if (!session.merge(failure)) {
                session.report(BindFailures.rejected(span(session, path), path,
                        "the codec refused it", secret ? null : "the codec raised a configuration failure"));
            }
            if (!secret) {
                session.cause(failure);
            }
            return ComponentValue.failed(secret);
        } catch (final RuntimeException failure) {
            session.report(BindFailures.rejected(span(session, path), path,
                    "the codec refused it", secret ? null : reason(failure)));
            if (!secret) {
                session.cause(failure);
            }
            return ComponentValue.failed(secret);
        } finally {
            leaveCodecDepth(previousDepth);
        }
    }

    /**
     * Returns the current depth inherited from a codec re-entering the facade.
     *
     * @return active dynamic depth, or zero outside codec code
     */
    static int activeCodecDepth() {
        final Integer depth = CODEC_DEPTH.get();
        return depth == null ? 0 : depth;
    }

    /**
     * Reports whether application codec code is currently on this thread's stack.
     *
     * @return whether a codec nesting context is installed
     */
    private static boolean hasActiveCodec() {
        return CODEC_DEPTH.get() != null;
    }

    /**
     * Installs a codec depth while preserving an enclosing codec's larger depth.
     *
     * @param depth depth introduced by the current codec invocation
     * @return prior thread-local depth, or {@code null} when none was installed
     */
    @Nullable
    static Integer enterCodecDepth(final int depth) {
        final Integer previous = CODEC_DEPTH.get();
        CODEC_DEPTH.set(Math.max(previous == null ? 0 : previous, depth));
        return previous;
    }

    /**
     * Restores the codec depth that preceded one application callback.
     *
     * @param previous prior depth, or {@code null} when the callback was outermost
     */
    static void leaveCodecDepth(@Nullable final Integer previous) {
        if (previous == null) {
            CODEC_DEPTH.remove();
        } else {
            CODEC_DEPTH.set(previous);
        }
    }

    /**
     * Converts one typed-read outcome to a component result and diagnostic.
     *
     * @param session active session
     * @param section owning record section
     * @param path selected absolute path
     * @param component resolved component
     * @param shape owning record shape
     * @param read classified source read
     * @param outcome typed conversion outcome
     * @param secret whether the source entry is secret
     * @return component value or failure marker
     */
    @NotNull
    private static ComponentValue outcome(@NotNull final BindSession session, @NotNull final XiniPath section,
                                          @NotNull final XiniPath path, @NotNull final ComponentShape component,
                                          @NotNull final RecordShape shape, @NotNull final EntryRead read,
                                          @NotNull final ReadOutcome<?> outcome, final boolean secret) {
        if (outcome instanceof final ReadOutcome.Value<?> success) {
            return ComponentValue.success(success.value(), secret);
        }
        if (outcome instanceof ReadOutcome.Computed<?>) {
            session.report(AccessFailures.scriptDeniedDiagnostic(
                    session.state(), section, path, operation(component, shape)));
        } else if (outcome instanceof final ReadOutcome.Fault<?> fault) {
            session.report(AccessFailures.bindingFaultDiagnostic(
                    session.state(), read.entry(), section, path, operation(component, shape), fault));
        } else if (read.isComputedNone()) {
            session.report(AccessFailures.computedNoneDiagnostic(
                    session.state(), section, path, operation(component, shape)));
        } else if (outcome instanceof final ReadOutcome.Absent<?> absent) {
            session.report(AccessFailures.missingKeyDiagnostic(session.state(), section, path,
                    operation(component, shape), absent.section(), null));
        }
        return ComponentValue.failed(secret);
    }

    /**
     * Evaluates a computed read whose scripts run, as a getter would, and reports a failing script.
     *
     * <p>Every other read is returned as it is. A script failure becomes one collected diagnostic, already redacted
     * for a secret key, so binding goes on with the next component.
     *
     * @param session active session
     * @param section owning record section, the base of the diagnostic
     * @param located located read
     * @param operation accessor name
     * @return the located read or the read of the result, or {@code null} after a reported failure
     */
    @Nullable
    private static EntryRead evaluated(@NotNull final BindSession session, @NotNull final XiniPath section,
                                       @NotNull final EntryRead located, @NotNull final String operation) {
        return switch (ComputedReads.resolve(session.state(), located)) {
            case final ComputedReads.Outcome.Read read -> read.read();
            case final ComputedReads.Outcome.Failed failed -> {
                session.report(AccessFailures.scriptFailedDiagnostic(
                        session.state(), section, located.path(), operation, failed.failure()));
                yield null;
            }
            case final ComputedReads.Outcome.Broken broken -> {
                session.report(AccessFailures.scriptBrokenDiagnostic(
                        session.state(), section, located.path(), operation, broken.diagnostic()));
                yield null;
            }
        };
    }

    /**
     * Reports whether a selected path is a computed key whose script evaluates to {@code None}.
     *
     * <p>An optional component reads such a key as absent. A failing script is no {@code None}; the component reader
     * reports it.
     *
     * @param session active session
     * @param path selected absolute path
     * @return {@code true} for a computed key whose result is {@code None}
     */
    private static boolean isComputedNone(@NotNull final BindSession session, @NotNull final XiniPath path) {
        final EntryRead located = session.state().read(path);
        return ComputedReads.evaluates(session.state(), located)
                && ComputedReads.resolve(session.state(), located) instanceof final ComputedReads.Outcome.Read read
                && read.read().isComputedNone();
    }

    /**
     * Reports whether a read holds a secret value, such as the result of a script that read a secret key.
     *
     * @param read located or evaluated read
     * @return {@code true} if the read's value is a secret carrier
     */
    private static boolean isSecret(@NotNull final EntryRead read) {
        return read.kind() == EntryRead.Kind.VALUE && read.value() instanceof XiniValue.Secret;
    }

    /**
     * Reports direct names below a record section that no component claimed.
     *
     * @param session active session
     * @param section bound section
     * @param record bound record name
     * @param claimed direct names claimed by components
     * @param options effective options
     */
    private static void reportUnknown(@NotNull final BindSession session, @NotNull final XiniPath section,
                                      @NotNull final String record, @NotNull final Set<String> claimed,
                                      @NotNull final BindOptions options) {
        if (options.ignoresUnknownKeys()) {
            return;
        }
        final SectionListing listing = SectionListing.of(session.state(), section);
        final LinkedHashMap<String, Unknown> unknown = new LinkedHashMap<>();
        for (int index = 0; index < listing.relativePaths().size(); index++) {
            final XiniPath relative = listing.relativePaths().get(index);
            final String name = relative.segments().getFirst();
            final ResolvedEntry entry = listing.reads().get(index).entry();
            final int below = relative.segments().size() > 1 ? 1 : 0;
            unknown.compute(name, (ignored, current) -> current == null
                    ? new Unknown(entry, below) : current.withEntry(entry, below));
        }
        final boolean optionsGiven = session.optionsGiven();
        for (final XiniPath child : session.state().childSections(section)) {
            unknown.putIfAbsent(child.last(), new Unknown(null, 0));
        }
        for (final Map.Entry<String, Unknown> entry : unknown.entrySet()) {
            if (!claimed.contains(entry.getKey())) {
                final Unknown value = entry.getValue();
                session.report(BindFailures.unknown(section.child(entry.getKey()), value.first(), value.keysBelow(),
                        record, options.isStrict(), optionsGiven));
            }
        }
    }

    /**
     * Reports child sections or own keys not consumed by a section-backed map.
     *
     * @param session active session
     * @param section map section
     * @param record bound record name
     * @param claimed child names consumed by the map
     * @param options effective options
     */
    private static void reportMapUnknown(@NotNull final BindSession session, @NotNull final XiniPath section,
                                         @NotNull final String record, @NotNull final Set<String> claimed,
                                         @NotNull final BindOptions options) {
        reportUnknown(session, section, record, claimed, options);
    }

    /**
     * Aggregates the first site and count for one direct unknown child.
     *
     * @param first first listed entry, or {@code null}
     * @param keysBelow listed key count strictly beneath the child, without a key of the child's own name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Unknown(@Nullable ResolvedEntry first, int keysBelow) {

        /**
         * Adds one listed entry while preserving the first source site.
         *
         * @param entry current listed entry, or {@code null}
         * @param below {@code 1} for a key beneath the child, {@code 0} for a key of the child's own name
         * @return updated aggregate
         */
        @NotNull
        private Unknown withEntry(@Nullable final ResolvedEntry entry, final int below) {
            return new Unknown(this.first == null ? entry : this.first, this.keysBelow + below);
        }
    }

    /**
     * Reports whether at least one key at or below a node is secret.
     *
     * @param session active session
     * @param path node path
     * @return whether the path or one of its descendants is secret
     */
    static boolean secretBelow(@NotNull final BindSession session, @NotNull final XiniPath path) {
        final EntryRead exact = session.state().read(path);
        if ((exact.kind() == EntryRead.Kind.VALUE && exact.value() instanceof XiniValue.Secret)
                || (exact.entry() != null && exact.entry().isSecret())) {
            return true;
        }
        for (final EntryRead read : session.state().entriesBelow(path)) {
            if ((read.kind() == EntryRead.Kind.VALUE && read.value() instanceof XiniValue.Secret)
                    || (read.entry() != null && read.entry().isSecret())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the selected value span when one exists.
     *
     * @param session active session
     * @param path selected absolute path
     * @return value or key span, or {@code null} when the path has no entry
     */
    @Nullable
    private static Span span(@NotNull final BindSession session, @NotNull final XiniPath path) {
        final ResolvedEntry entry = session.state().resolvedEntry(path);
        if (entry == null) {
            return null;
        }
        final Span value = entry.winner().declaration().valueSpan();
        return value == null ? entry.winner().declaration().keySpan() : value;
    }

    /**
     * Returns a component-specific diagnostic operation description.
     *
     * @param component resolved component
     * @param shape owning record shape
     * @return bounded operation description
     */
    @NotNull
    private static String operation(@NotNull final ComponentShape component, @NotNull final RecordShape shape) {
        return "bind for component `" + component.name() + "` of `" + shape.type().getSimpleName() + '`';
    }

    /**
     * Casts the required scalar target after shape resolution.
     *
     * @param component resolved scalar or composite component
     * @return non-null erased conversion target
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static JavaTarget target(@NotNull final ComponentShape component) {
        return Objects.requireNonNull(component.target(), "target");
    }

    /**
     * Returns a bounded throwable reason for an untainted failure.
     *
     * @param failure application failure
     * @return exception class and optional message
     */
    @NotNull
    static String reason(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return failure.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + Bounded.head(message));
    }

    /**
     * Reports whether any constructor argument failed.
     *
     * @param arguments constructor argument slots
     * @return whether at least one slot holds the failure marker
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean failed(@NotNull final Object[] arguments) {
        for (final Object argument : arguments) {
            if (argument == FAILED) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds one component's candidate selection.
     *
     * @param paths present candidate paths
     * @param sites positioned entries or section paths
     * @param secret whether a selected exact entry is secret
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Selection(@NotNull List<XiniPath> paths, @NotNull List<Object> sites, boolean secret) {

        /**
         * Reports whether no candidate is present.
         *
         * @return missing flag
         */
        boolean missing() {
            return this.paths.isEmpty();
        }

        /**
         * Reports whether several candidates are present.
         *
         * @return ambiguity flag
         */
        boolean ambiguous() {
            return this.paths.size() > 1;
        }

        /**
         * Returns the unique selected path.
         *
         * @return unique path, or {@code null}
         */
        @Nullable
        XiniPath path() {
            return this.paths.size() == 1 ? this.paths.getFirst() : null;
        }
    }

    /**
     * Holds one component value and its secret-taint state.
     *
     * @param value component value, or the failed marker
     * @param secret secret-taint flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ComponentValue(@NotNull Object value, boolean secret) {

        /**
         * Creates one successful value.
         *
         * @param value non-null component value
         * @param secret secret-taint flag
         * @return successful value
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        static ComponentValue success(@NotNull final Object value, final boolean secret) {
            return new ComponentValue(Objects.requireNonNull(value, "value"), secret);
        }

        /**
         * Creates one failed component value.
         *
         * @param secret secret-taint flag
         * @return failed marker
         */
        @NotNull
        static ComponentValue failed(final boolean secret) {
            return new ComponentValue(FAILED, secret);
        }

        /**
         * Reports whether a value is available.
         *
         * @return success flag
         */
        @SuppressWarnings("ReferenceEquality")
        boolean succeeded() {
            return this.value != FAILED;
        }
    }
}
