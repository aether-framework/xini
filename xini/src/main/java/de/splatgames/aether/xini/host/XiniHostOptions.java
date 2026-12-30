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

package de.splatgames.aether.xini.host;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.internal.bridge.Cancellations;
import de.splatgames.aether.xini.model.XiniCancellation;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Collects the settings a host gives a loader beyond its builder: framework resolvers, a cancellation token, and
 * the settings and live changes of a state image.
 *
 * <p>A host hands the options to {@link de.splatgames.aether.xini.load.XiniLoader.Builder#host(XiniHostOptions)}. A
 * later call of {@code host(..)} replaces the options of an earlier one as a whole; options are never merged.
 *
 * <h2>Resolvers</h2>
 * {@link #resolver(ResourceResolver)} appends a framework resolver to the resolver chain of every load, reload and
 * save of the loader. The chain asks, in this order: the resolver of the root source, the file-system resolver of
 * {@code root(..)} and {@code allowRoot(..)}, the in-memory files of {@code files(..)}, the class-path resources of
 * {@code resources(..)} in call order, and then the resolvers of these options in call order. A host resolver
 * therefore answers an include only when every resolver before it reports "not found"; a "denied" answer of an
 * earlier resolver ends the search. A file a host resolver supplied is a resource of the host: a write to one of its
 * keys is refused with {@link de.splatgames.aether.xini.store.XiniWritability#SOURCE_IS_RESOURCE} under every write
 * policy, and no save writes it. Integrity checks of included files are a decorator around such a resolver: the host
 * supplies it and compares the hashes it expects.
 *
 * <h2>Cancellation</h2>
 * {@link #cancelWhen(XiniCancellation)} sets the token that cancels a load, a reload and a save of the loader; the
 * last call wins, and {@link #cancelledWhen()} returns it. A cancelled load or reload throws
 * {@link de.splatgames.aether.xini.exception.XiniCancelledException} ({@code XINI5014}) from both the throwing and the
 * {@code try} form; a reload keeps the previous state. A save asks the token before each file and while it writes
 * one, and then throws the same exception. Cancelled before its first file, it leaves the files and the pending
 * changes untouched; cancelled later, it keeps the files it wrote, their changes no longer count as unsaved, and the
 * other changes stay pending. Once an operation completed, the token has no effect on the state it produced: reads
 * never end as cancelled.
 *
 * <h2>Settings of a state image</h2>
 * {@link #settings(Map)} hands a loader the settings a state image of another loader carries
 * ({@link de.splatgames.aether.xini.runtime.eval.StateImage#settings()}): its profile, forced level, version marker,
 * INI section separator, limits and preprocessor symbols. They replace the loader's own, so that a load in another
 * process means what the host's load meant; overrides become lenient, because a host load that succeeded had no
 * refused override. A script worker uses this door; an ordinary host has no reason to.
 *
 * <h2>Live changes of a state image</h2>
 * {@link #live(Function, Collection)} hands a loader the live changes of another loader's configuration: the changed
 * values ({@link de.splatgames.aether.xini.runtime.eval.StateImage#changes()}) and the removed keys
 * ({@link de.splatgames.aether.xini.runtime.eval.StateImage#removed()}). A loaded configuration starts as if each of
 * them had been made by a volatile change: getters, listings and scripts see one state with the new values, the
 * inserted keys and none of the removed ones from the first read on, a script bound to a changed or a removed key is
 * never evaluated, and nothing is left to save. The files are loaded and checked as they are. Their {@code check}
 * declarations do not run in such a load, because the other configuration has run them against these changes. A script
 * worker uses this door as well; an application changes keys with
 * {@link de.splatgames.aether.xini.XiniConfig#set(String, Object)} and
 * {@link de.splatgames.aether.xini.XiniConfig#remove(String)}.
 *
 * <h2>Contract</h2>
 * Instances are immutable; every {@code resolver}, {@code cancelWhen}, {@code settings} and {@code live} call
 * returns a new instance. Equality is identity, because resolvers and tokens have no value equality.
 * {@link #toString()} shows counts only.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe. A resolver is called on the thread that loads, reloads or saves, and by several such
 * threads at once when the loader is shared; the token is polled the same way. Both have to be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniHost
 */
@ApiStatus.Experimental
public final class XiniHostOptions {

    /**
     * Options without any setting.
     */
    @NotNull
    private static final XiniHostOptions NONE = new XiniHostOptions(List.of(), XiniCancellation.NONE, Map.of(),
            null, List.of());

    /**
     * Resolvers of the host in call order.
     */
    @NotNull
    private final List<ResourceResolver> resolvers;

    /**
     * Token that cancels loads, reloads and saves.
     */
    @NotNull
    private final XiniCancellation cancellation;

    /**
     * The same token as a framework token, converted once so that every call returns one object.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Cancellation frameworkCancellation;

    /**
     * Settings of a state image, empty when none were given.
     */
    @NotNull
    private final @Unmodifiable SequencedMap<String, String> settings;

    /**
     * Answers the live values every loaded configuration starts with, or {@code null} when no live changes were given.
     */
    @Nullable
    private final Function<List<QuantityTypes>, Map<XiniPath, XiniValue>> values;

    /**
     * Keys that are absent from every loaded configuration, empty when none were given.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> removed;

    /**
     * Stores already copied settings.
     *
     * @param resolvers immutable resolvers in call order
     * @param cancellation token of the host
     * @param settings immutable settings of a state image
     * @param values answers the live values, or {@code null} without live changes
     * @param removed immutable removed keys in path order
     */
    private XiniHostOptions(@NotNull final List<ResourceResolver> resolvers,
                            @NotNull final XiniCancellation cancellation, @NotNull final Map<String, String> settings,
                            @Nullable final Function<List<QuantityTypes>, Map<XiniPath, XiniValue>> values,
                            @NotNull final List<XiniPath> removed) {
        this.resolvers = resolvers;
        this.cancellation = cancellation;
        this.frameworkCancellation = Cancellations.toNodes(cancellation);
        this.settings = Collections.unmodifiableSequencedMap(new TreeMap<>(settings));
        this.values = values;
        this.removed = removed;
    }

    /**
     * Returns options without any setting: no host resolver, and {@link XiniCancellation#NONE} as the token.
     *
     * @return the shared empty options
     */
    @NotNull
    @Contract(pure = true)
    public static XiniHostOptions none() {
        return NONE;
    }

    /**
     * Returns a copy that appends a framework resolver to the end of the resolver chain.
     *
     * <p>Sources the resolver answers are never written. The same resolver may be appended more than once; it is then
     * asked once per position.
     *
     * @param resolver resolver of the host
     * @return new options with the resolver after every earlier one
     * @throws NullPointerException if {@code resolver} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public XiniHostOptions resolver(@NotNull final ResourceResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final List<ResourceResolver> next = new ArrayList<>(this.resolvers.size() + 1);
        next.addAll(this.resolvers);
        next.add(resolver);
        return new XiniHostOptions(List.copyOf(next), this.cancellation, this.settings, this.values, this.removed);
    }

    /**
     * Returns a copy whose token cancels a load, a reload or a save; it replaces an earlier token.
     *
     * @param token token of the host, {@link XiniCancellation#NONE} for none
     * @return new options with the token
     * @throws NullPointerException if {@code token} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public XiniHostOptions cancelWhen(@NotNull final XiniCancellation token) {
        return new XiniHostOptions(this.resolvers, Objects.requireNonNull(token, "token"), this.settings,
                this.values, this.removed);
    }

    /**
     * Returns a copy whose framework token cancels a load, a reload or a save; it replaces an earlier token.
     *
     * @param cancellation framework token of the host, {@link Cancellation#NONE} for none
     * @return new options with the token
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @deprecated the facade states no type of Aether Nodes; use {@link #cancelWhen(XiniCancellation)}, which takes
     *             the same lambda or method reference; removed in 1.0
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Deprecated(since = "0.2.0", forRemoval = true)
    public XiniHostOptions cancellation(@NotNull final Cancellation cancellation) {
        return this.cancelWhen(Cancellations.toXini(Objects.requireNonNull(cancellation, "cancellation")));
    }

    /**
     * Returns a copy that loads with the settings of a state image; they replace earlier ones.
     *
     * <p>The loader checks the settings when {@code host(..)} is called and throws there if one is unknown or
     * malformed. A setting the map does not name keeps the loader's value.
     *
     * @param settings settings by name, as {@link de.splatgames.aether.xini.runtime.eval.StateImage#settings()} holds
     *                 them; empty for none
     * @return new options with the settings
     * @throws NullPointerException if {@code settings}, a name or a value is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public XiniHostOptions settings(@NotNull final Map<String, String> settings) {
        Objects.requireNonNull(settings, "settings");
        for (final Map.Entry<String, String> entry : settings.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "settings key");
            Objects.requireNonNull(entry.getValue(), "settings value");
        }
        return new XiniHostOptions(this.resolvers, this.cancellation, settings, this.values,
                this.removed);
    }

    /**
     * Returns a copy whose loads start with the live changes of another configuration; they replace those of an earlier
     * call.
     *
     * <p>The {@code check} declarations of the files do not run in such a load, whatever its other options say, even
     * if there is no change. A removed key the loaded files do not define is ignored. A reload treats the changes like
     * volatile ones: without an option that keeps those, the values of the files are back.
     *
     * <p>The function is called once per successful load, because the types of quantity values come from the loaded
     * files. An exception it throws reaches the caller of the load unchanged. A load fails with an
     * {@link IllegalArgumentException} if the map names the root or a removed key or holds a script.
     *
     * @param values answers the changed values by absolute key for the quantity types the files declare, in load
     *               order; a value wrapped in {@link XiniValue.Secret} makes its key secret; keys the files do not
     *               define are listed after the others in the order of the map; it must be thread-safe if the loader
     *               is shared
     * @param removed absolute removed keys in any order; a repeated key counts once; empty for none
     * @return new options with the changes
     * @throws NullPointerException if an argument or a removed key is {@code null}
     * @throws IllegalArgumentException if a removed key is the root
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public XiniHostOptions live(@NotNull final Function<List<QuantityTypes>, Map<XiniPath, XiniValue>> values,
                                @NotNull final Collection<XiniPath> removed) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(removed, "removed");
        for (final XiniPath path : removed) {
            if (Objects.requireNonNull(path, "removed key").isRoot()) {
                throw new IllegalArgumentException("the root is not a key and cannot be removed");
            }
        }
        return new XiniHostOptions(this.resolvers, this.cancellation, this.settings, values,
                List.copyOf(new TreeSet<>(removed)));
    }

    /**
     * Returns the function that answers the live values every loaded configuration starts with.
     *
     * @return the function given to {@link #live(Function, Collection)}, or {@code null} when no live changes were
     *         given
     */
    @Nullable
    @Contract(pure = true)
    public Function<List<QuantityTypes>, Map<XiniPath, XiniValue>> liveValues() {
        return this.values;
    }

    /**
     * Returns the keys a live change removed from every loaded configuration.
     *
     * @return immutable distinct keys in path order; empty when none were given
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> liveRemovals() {
        return this.removed;
    }

    /**
     * Returns the settings of a state image.
     *
     * @return immutable settings by name, in name order; empty when none were given
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<String, String> settings() {
        return this.settings;
    }

    /**
     * Returns the resolvers of the host.
     *
     * @return immutable resolvers in call order, empty when none was appended
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ResourceResolver> resolvers() {
        return this.resolvers;
    }

    /**
     * Returns the token that cancels loads, reloads and saves.
     *
     * @return the token given to {@link #cancelWhen(XiniCancellation)}, {@link XiniCancellation#NONE} when none was set
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public XiniCancellation cancelledWhen() {
        return this.cancellation;
    }

    /**
     * Returns the token that cancels loads, reloads and saves as a framework token.
     *
     * @return the token given to {@link #cancellation(Cancellation)}, a framework token that asks the token given to
     *         {@link #cancelWhen(XiniCancellation)}, or {@link Cancellation#NONE} when none was set; the same object on
     *         every call of these options
     * @deprecated the facade states no type of Aether Nodes; use {@link #cancelledWhen()}; removed in 1.0
     */
    @NotNull
    @Contract(pure = true)
    @Deprecated(since = "0.2.0", forRemoval = true)
    public Cancellation cancellation() {
        return this.frameworkCancellation;
    }

    /**
     * Returns the number of resolvers and whether a token is set, never the resolvers, the token, a
     * setting or a live change.
     *
     * @return for example {@code XiniHostOptions[resolvers=1, cancellation=set]}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniHostOptions[resolvers=" + this.resolvers.size() + ", cancellation="
                + (this.cancellation == XiniCancellation.NONE ? "none" : "set") + ']';
    }
}
