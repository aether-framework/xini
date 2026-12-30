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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.bridge.NodeAccess;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.read.SectionListing;
import de.splatgames.aether.xini.internal.read.TypedReads;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements a public codec node over one captured binding session.
 *
 * <p>Element nodes retain their owning entry solely for source diagnostics. A secret composite wraps every child value
 * before conversion, preserving the same non-disclosure behavior as typed getters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodeView implements XiniNode, NodeAccess {

    /**
     * Active binding session.
     */
    @NotNull
    private final BindSession session;

    /**
     * Absolute owning path.
     */
    @NotNull
    private final XiniPath path;

    /**
     * Direct list or map element value, or {@code null} for a path node.
     */
    @Nullable
    private final XiniValue element;

    /**
     * Owning resolved entry for an element, or {@code null} when unavailable.
     */
    @Nullable
    private final ResolvedEntry owner;

    /**
     * Position inside a composite value, or the empty string for a path node.
     */
    @NotNull
    private final String position;

    /**
     * Current record or codec nesting depth.
     */
    private final int depth;

    /**
     * Codec-usage recorder for one codec root, or {@code null} for internal child nodes.
     */
    @Nullable
    private final CodecReads.Usage usage;

    /**
     * Creates one path node.
     *
     * @param session active binding session
     * @param path absolute path
     * @param depth current nesting depth
     * @throws NullPointerException if an argument is {@code null}
     */
    NodeView(@NotNull final BindSession session, @NotNull final XiniPath path, final int depth) {
        this(session, path, null, null, "", depth, null);
    }

    /**
     * Creates one codec root that records section-view access.
     *
     * @param session active binding session
     * @param path absolute path
     * @param depth current nesting depth
     * @param usage codec-usage recorder
     * @throws NullPointerException if an argument is {@code null}
     */
    NodeView(@NotNull final BindSession session, @NotNull final XiniPath path, final int depth,
             @NotNull final CodecReads.Usage usage) {
        this(session, path, null, null, "", depth, Objects.requireNonNull(usage, "usage"));
    }

    /**
     * Creates one composite element node.
     *
     * @param session active binding session
     * @param path owning absolute path
     * @param element direct element value
     * @param owner owning resolved entry
     * @param position composite position suffix
     * @param depth current nesting depth
     * @throws NullPointerException if {@code session}, {@code path} or {@code position} is {@code null}
     */
    private NodeView(@NotNull final BindSession session, @NotNull final XiniPath path,
                     @Nullable final XiniValue element, @Nullable final ResolvedEntry owner,
                     @NotNull final String position, final int depth) {
        this(session, path, element, owner, position, depth, null);
    }

    /**
     * Creates one node with an optional codec-usage recorder.
     *
     * @param session active binding session
     * @param path owning absolute path
     * @param element direct element value, or {@code null}
     * @param owner owning resolved entry, or {@code null}
     * @param position composite position suffix
     * @param depth current nesting depth
     * @param usage codec-usage recorder, or {@code null}
     * @throws NullPointerException if {@code session}, {@code path} or {@code position} is {@code null}
     */
    private NodeView(@NotNull final BindSession session, @NotNull final XiniPath path,
                     @Nullable final XiniValue element, @Nullable final ResolvedEntry owner,
                     @NotNull final String position, final int depth, @Nullable final CodecReads.Usage usage) {
        this.session = Objects.requireNonNull(session, "session");
        this.path = Objects.requireNonNull(path, "path");
        this.element = element;
        this.owner = owner;
        this.position = Objects.requireNonNull(position, "position");
        this.depth = depth;
        this.usage = usage;
    }

    /**
     * Reports whether a path or element has a value.
     *
     * @return value-presence flag
     */
    @Override
    public boolean isValue() {
        return this.element != null || this.session.state().read(this.path).kind()
                != EntryRead.Kind.ABSENT;
    }

    /**
     * Returns a stored value without revealing a secret.
     *
     * @return model value or secret wrapper
     * @throws XiniDecodeException if this is a section-only node
     * @throws XiniScriptDeniedException if this is a computed path whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed path fails
     * @throws XiniMissingKeyException if the script of a computed path evaluates to {@code None}
     */
    @NotNull
    @Override
    public XiniValue value() {
        if (this.element != null) {
            return this.element;
        }
        final EntryRead read = this.evaluated();
        return switch (read.kind()) {
            case VALUE -> TypedReads.value(read);
            case COMPUTED -> throw this.scriptDenied(read);
            case ABSENT -> throw new XiniDecodeException('`' + this.path.toString() + "` is a section, not a value");
        };
    }

    /**
     * Returns a stored value with the payload of a secret revealed, for a codec that decodes it.
     *
     * @return model value, the payload for a secret
     * @throws XiniDecodeException if this is a section-only node
     * @throws XiniScriptDeniedException if this is a computed path whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed path fails
     * @throws XiniMissingKeyException if the script of a computed path evaluates to {@code None}
     */
    @NotNull
    @Override
    public XiniValue revealedValue() {
        return SecretValues.unmask(this.value());
    }

    /**
     * Returns a section view at a path node.
     *
     * @return immutable section view
     * @throws XiniDecodeException if this is an element or no keys lie below the value
     */
    @NotNull
    @Override
    public XiniSection section() {
        if (this.element != null) {
            throw new XiniDecodeException("a list or map element is not a section");
        }
        if (!this.path.isRoot() && !this.session.state().hasSection(this.path)
                && !SectionListing.hasListedEntry(this.session.state(), this.path)) {
            throw new XiniDecodeException('`' + this.path.toString() + "` is a value without keys below it");
        }
        if (this.usage != null) {
            this.usage.recordSectionRead();
        }
        return this.path.isRoot() ? this.session.root() : this.session.root().view(this.path);
    }

    /**
     * Returns the absolute owning path.
     *
     * @return path
     */
    @NotNull
    @Override
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the quantity records the loader of the read state registered, which a token read of record elements
     * needs and only meets while it decodes.
     *
     * @return quantity records of the bound state
     * @since 0.2.0
     */
    @NotNull
    QuantityRecords quantityRecords() {
        return this.session.state().quantityRecords();
    }

    /**
     * Reads one scalar through the same conversion matrix as a typed getter.
     *
     * @param <T> result type
     * @param type exact target class
     * @param size size-row flag
     * @return converted scalar
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws XiniDecodeException if the scalar class is unsupported or the node has no value
     * @throws RuntimeException if conversion otherwise fails
     */
    @NotNull
    @Override
    public <T> T read(@NotNull final Class<T> type, final boolean size) {
        Objects.requireNonNull(type, "type");
        final JavaTarget<T> target = target(type, size);
        if (target == null) {
            throw new XiniDecodeException("unsupported scalar class: " + type.getName());
        }
        final EntryRead located = this.located();
        final ReadOutcome<T> outcome = TypedReads.read(located, target, TypedReads.Shape.SCALAR, false);
        if (outcome instanceof final ReadOutcome.Value<T> success) {
            return success.value();
        }
        throw this.accessFailure(located, outcome, null);
    }

    /**
     * {@inheritDoc}
     *
     * @param <T> requested type
     * @param type requested scalar class
     * @param kind what the element is read for
     * @return the converted value
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniDecodeException if the class has no conversion
     * @since 0.2.0
     */
    @NotNull
    @Override
    public <T> T readElement(@NotNull final Class<T> type, @NotNull final Element kind) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(kind, "kind");
        final JavaTarget<T> target = JavaTarget.of(type);
        if (target == null) {
            throw new XiniDecodeException("unsupported scalar class: " + type.getName());
        }
        final EntryRead located = this.located();
        final ReadOutcome<T> outcome = elementRead(located, target, kind);
        if (outcome instanceof final ReadOutcome.Value<T> success) {
            return success.value();
        }
        throw this.accessFailure(located, outcome, kind);
    }

    /**
     * Reads one element strictly and then with the fallbacks of its kind.
     *
     * @param <T> result type
     * @param located element read
     * @param target Java target
     * @param kind kind of read
     * @return outcome of the first read that applies
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T> ReadOutcome<T> elementRead(@NotNull final EntryRead located,
                                                  @NotNull final JavaTarget<T> target,
                                                  @NotNull final Element kind) {
        final ReadOutcome<T> strict = TypedReads.read(located, target, TypedReads.Shape.SCALAR, false);
        if (!(strict instanceof final ReadOutcome.Fault<T> fault)) {
            return strict;
        }
        if (kind == Element.RELAXED_BINDING && target.type().isEnum()
                && fault.code() == XiniAccessCodes.ENUM_CONSTANT_UNKNOWN) {
            return TypedReads.read(located, target, TypedReads.Shape.SCALAR, true);
        }
        if (target == JavaTarget.LONG
                && SecretValues.unmask(TypedReads.value(located)) instanceof XiniValue.Size) {
            return (ReadOutcome<T>) TypedReads.read(located, JavaTarget.SIZE, TypedReads.Shape.SCALAR, false);
        }
        return strict;
    }

    /**
     * Reads a quantity of one named type through the strict quantity conversion.
     *
     * <p>Every failure of the conversion is the one {@code getQuantity} raises, except that a type mismatch names the
     * requested type as its expectation, not {@code quantity}; a quantity of another type is a type mismatch whose
     * expectation is the requested name and whose finding is the type of the value. Type names are no view of the
     * value, so a secret value shows them too.
     *
     * @param typeName name of the expected quantity type
     * @return the quantity
     * @throws NullPointerException if {@code typeName} is {@code null}
     * @throws RuntimeException if the node holds no quantity of that type
     */
    @NotNull
    @Override
    public XiniQuantity readQuantity(@NotNull final String typeName) {
        Objects.requireNonNull(typeName, "typeName");
        final EntryRead located = this.located();
        final ReadOutcome<XiniQuantity> outcome = TypedReads.read(
                located, JavaTarget.QUANTITY, TypedReads.Shape.SCALAR, false);
        if (!(outcome instanceof final ReadOutcome.Value<XiniQuantity> success)) {
            // A value of another kind is reported against the named type, which is what the caller expects here.
            final ReadOutcome<XiniQuantity> named = outcome instanceof final ReadOutcome.Fault<XiniQuantity> fault
                    && fault.code() == de.splatgames.aether.xini.diagnostic.XiniAccessCodes.TYPE_MISMATCH
                    ? new ReadOutcome.Fault<>(fault.code(), Bounded.head(typeName), fault.found(), fault.at(),
                    fault.lenientReads(), fault.detail(), fault.advice())
                    : outcome;
            throw this.accessFailure(located, named, null);
        }
        final XiniQuantity quantity = success.value();
        if (!quantity.type().name().equals(typeName)) {
            throw this.accessFailure(located, new ReadOutcome.Fault<>(
                    de.splatgames.aether.xini.diagnostic.XiniAccessCodes.TYPE_MISMATCH,
                    Bounded.head(typeName), Bounded.head(quantity.type().name()), "", false, null), null);
        }
        return quantity;
    }

    /**
     * Returns element nodes for one list value.
     *
     * @return immutable source-order nodes
     * @throws RuntimeException if this node is not a list value
     */
    @NotNull
    @Override
    public List<?> elements() {
        final EntryRead located = this.located();
        final XiniValue accessed = this.value();
        final boolean secret = accessed instanceof XiniValue.Secret;
        final XiniValue unmasked = secret ? SecretValues.reveal((XiniValue.Secret) accessed) : accessed;
        if (!(unmasked instanceof final XiniValue.ListValue list)) {
            throw this.typeMismatch(located, "list", accessed.type().name());
        }
        final ResolvedEntry entry = located.entry();
        final List<XiniNode> result = new ArrayList<>(list.elements().size());
        for (int index = 0; index < list.elements().size(); index++) {
            final XiniValue value = list.elements().get(index);
            final XiniValue protectedValue = secret ? XiniValue.secret(value) : value;
            result.add(new NodeView(this.session, this.path, protectedValue, entry,
                    (secret ? "" : this.position + '[' + index + ']'), this.depth));
        }
        return List.copyOf(result);
    }

    /**
     * Returns entry nodes for one map value or section's own keys.
     *
     * @return unmodifiable insertion-ordered node map
     * @throws RuntimeException if neither supported shape exists
     */
    @NotNull
    @Override
    public Map<String, ?> entries() {
        return this.entries(false);
    }

    /**
     * Returns entry nodes for a record-valued map, including direct child sections.
     *
     * @return unmodifiable insertion-ordered node map
     * @throws RuntimeException if neither supported shape exists
     */
    @NotNull
    @Override
    public Map<String, ?> recordEntries() {
        return this.entries(true);
    }

    /**
     * Returns supported map entries with optional child-section nodes.
     *
     * @param includeSections whether child sections are map entries
     * @return unmodifiable insertion-ordered node map
     * @throws RuntimeException if neither supported shape exists
     */
    @NotNull
    private Map<String, ?> entries(final boolean includeSections) {
        final EntryRead located = this.located();
        if (located.kind() == EntryRead.Kind.VALUE) {
            final XiniValue accessed = TypedReads.value(located);
            final boolean secret = accessed instanceof XiniValue.Secret;
            final XiniValue unmasked = secret ? SecretValues.reveal((XiniValue.Secret) accessed) : accessed;
            if (unmasked instanceof final XiniValue.MapValue map) {
                final LinkedHashMap<String, XiniNode> result = new LinkedHashMap<>();
                for (final Map.Entry<String, XiniValue> entry : map.entries().entrySet()) {
                    final XiniValue protectedValue = secret ? XiniValue.secret(entry.getValue()) : entry.getValue();
                    result.put(entry.getKey(), new NodeView(this.session, this.path, protectedValue, located.entry(),
                            (secret ? "" : this.position + "[\"" + entry.getKey() + "\"]"), this.depth));
                }
                return Collections.unmodifiableMap(result);
            }
        } else if (located.kind() == EntryRead.Kind.COMPUTED) {
            throw this.scriptDenied(located);
        }
        if (this.element == null && (this.path.isRoot()
                || this.session.state().hasSection(this.path)
                || SectionListing.hasListedEntry(this.session.state(), this.path))) {
            if (this.usage != null) {
                this.usage.recordSectionRead();
            }
            final SectionListing listing = SectionListing.of(this.session.state(), this.path);
            final LinkedHashMap<String, XiniNode> result = new LinkedHashMap<>();
            for (final XiniPath relative : listing.relativePaths()) {
                if (relative.length() == 1) {
                    result.putIfAbsent(relative.last(),
                            new NodeView(this.session, this.path.child(relative.last()), this.depth));
                }
            }
            if (includeSections) {
                for (final XiniPath child : this.session.state().childSections(this.path)) {
                    result.putIfAbsent(child.last(), new NodeView(this.session, child, this.depth));
                }
            }
            return Collections.unmodifiableMap(result);
        }
        final String found = located.kind() == EntryRead.Kind.VALUE
                ? Objects.requireNonNull(located.value(), "value").type().name() : "section";
        throw this.typeMismatch(located, "map", found);
    }

    /**
     * Binds a nested record using fresh default binding options, the caller lookup and the unknown-key policy of the
     * enclosing bind.
     *
     * @param type record class
     * @param lookup caller lookup
     * @return bound record
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniDecodeException if this node is a list or map element
     * @throws XiniBindException if the nested record cannot bind
     */
    @NotNull
    @Override
    public Object bindRecord(@NotNull final Class<?> type, @NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(lookup, "lookup");
        if (this.element != null) {
            throw new XiniDecodeException("a list or map element is not a section");
        }
        if (this.usage != null) {
            this.usage.recordSectionRead();
        }
        return RecordBinder.bindNode(this.session, this.path, type,
                this.session.inheritUnknownKeys(BindOptions.defaults().withLookup(lookup)), this.depth + 1);
    }

    /**
     * Returns the located read for a path or element.
     *
     * @return classified read with an owning entry
     * @throws XiniDecodeException if an element has no owning entry
     */
    @NotNull
    private EntryRead located() {
        if (this.element == null) {
            return this.evaluated();
        }
        return EntryRead.value(this.path, this.owner, this.element, false, false);
    }

    /**
     * Reads the path node, evaluating a computed key whose scripts run as a getter does.
     *
     * @return the located read, or the read of the evaluated result
     * @throws XiniScriptFailedException if the script of the key fails
     * @throws XiniMissingKeyException if the script of the key evaluates to {@code None}
     */
    @NotNull
    private EntryRead evaluated() {
        final PublishedState state = this.session.state();
        final EntryRead read = ReadView.evaluate(state, this.readBase(), state.read(this.path), "decode");
        if (read.isComputedNone()) {
            throw Exceptions.missingKey(
                    AccessFailures.computedNone(state, this.readBase(), this.path, "decode"), this.path, null);
        }
        return read;
    }

    /**
     * Converts a non-success read outcome to its facade exception.
     *
     * @param located located read
     * @param outcome failed outcome
     * @param kind kind of element read, or {@code null} for a codec read
     * @return exception to throw
     */
    @NotNull
    private RuntimeException accessFailure(@NotNull final EntryRead located,
                                           @NotNull final ReadOutcome<?> outcome,
                                           @Nullable final Element kind) {
        if (outcome instanceof ReadOutcome.Computed<?>) {
            return this.scriptDenied(located);
        }
        if (outcome instanceof final ReadOutcome.Fault<?> fault) {
            final boolean remedy = kind != Element.TOKEN && fault.lenientReads();
            final ReadOutcome.Fault<?> positioned = this.position.isEmpty() && remedy == fault.lenientReads()
                    ? fault : new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(),
                    this.position + fault.at(), remedy, fault.detail());
            final Failure failure = this.typeFailure(located.entry(), positioned, kind);
            return Exceptions.type(failure, this.path, positioned.expected(), positioned.found());
        }
        return new XiniDecodeException("the node has no value");
    }

    /**
     * Words a type fault as the failing read words it: record binding names its own options.
     *
     * @param entry entry that holds the value, or {@code null} for an in-memory value
     * @param fault positioned fault
     * @param kind kind of element read, or {@code null} for a codec read
     * @return failure with one diagnostic
     * @since 0.2.0
     */
    @NotNull
    private Failure typeFailure(@Nullable final ResolvedEntry entry, @NotNull final ReadOutcome.Fault<?> fault,
                                @Nullable final Element kind) {
        final PublishedState state = this.session.state();
        if (kind == null || kind == Element.TOKEN) {
            return AccessFailures.typeFault(state, entry, this.readBase(), this.path, "decode", fault);
        }
        return Failure.of(DiagnosticList.of(List.of(AccessFailures.bindingFaultDiagnostic(
                state, entry, this.readBase(), this.path, "decode", fault))), state.plan());
    }

    /**
     * Creates a getter-compatible type-mismatch exception.
     *
     * @param located located value
     * @param expected expected XINI shape
     * @param found found XINI type
     * @return type exception
     */
    @NotNull
    private RuntimeException typeMismatch(@NotNull final EntryRead located, @NotNull final String expected,
                                          @NotNull final String found) {
        if (located.entry() == null) {
            return new XiniDecodeException("the node is not a " + expected + " value");
        }
        final ReadOutcome.Fault<Object> fault = new ReadOutcome.Fault<>(
                de.splatgames.aether.xini.diagnostic.XiniAccessCodes.TYPE_MISMATCH,
                expected, found, this.position, false, null);
        final Failure failure = AccessFailures.typeFault(
                this.session.state(), located.entry(), this.readBase(), this.path, "decode", fault);
        return Exceptions.type(failure, this.path, expected, found);
    }

    /**
     * Returns the section that owns a node key for getter-compatible diagnostic paths.
     *
     * @return parent section, or the root for a root node
     */
    @NotNull
    private XiniPath readBase() {
        final XiniPath parent = this.path.parent();
        return parent == null ? XiniPath.root() : parent;
    }

    /**
     * Creates a getter-compatible denied-script exception.
     *
     * @param located computed read
     * @return denied-script exception
     * @throws IllegalStateException if the computed read has no owning entry
     */
    @NotNull
    private XiniScriptDeniedException scriptDenied(@NotNull final EntryRead located) {
        if (located.entry() == null) {
            throw new IllegalStateException("a computed node requires an entry");
        }
        final Failure failure = Failure.of(DiagnosticList.of(List.of(AccessFailures.scriptDeniedDiagnostic(
                this.session.state(), this.readBase(), this.path, "decode"))), this.session.state().plan());
        return Exceptions.scriptDenied(
                failure, this.path, AccessFailures.scriptMode(this.session.state(), this.path));
    }

    /**
     * Resolves a scalar target, including the distinct byte-size row.
     *
     * @param <T> carrier type
     * @param type requested class
     * @param size size-row flag
     * @return conversion target, or {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> JavaTarget<T> target(@NotNull final Class<T> type, final boolean size) {
        return size ? (JavaTarget<T>) JavaTarget.SIZE : JavaTarget.of(type);
    }

    /**
     * Returns a value-free node summary.
     *
     * @return owning path and node kind
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniNode[" + Bounded.oneLine(Bounded.head(this.path + this.position)) + ']';
    }
}
