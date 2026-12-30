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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import de.splatgames.aether.xini.internal.script.ScriptHost;
import de.splatgames.aether.xini.internal.state.HostChanges;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Stores the immutable settings copied into one configured loader.
 *
 * <p>Paths are absolute and normalized before storage but are made real separately for every load. Resolver members
 * retain call order. Symbol values are deliberately absent from the string representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadSettings {

    /**
     * Deny-all option value used to delegate separator validation to the model.
     */
    @NotNull
    private static final XiniLoadOptions PROBE = XiniLoadOptions.of(
            XiniResolvers.snapshot(XiniResolvers.chain(List.of())));

    /**
     * Charset selected when no byte-order mark is present.
     */
    @NotNull
    private final Charset charset;

    /**
     * INI section separator or the model sentinel.
     */
    private final int iniSectionSeparator;

    /**
     * Host-forced root level, or null for automatic detection.
     */
    @Nullable
    private final XiniLevel forcedLevel;

    /**
     * Profile used for INI-level files.
     */
    @NotNull
    private final XiniProfile profile;

    /**
     * Whether extension-selected XINI files require a marker.
     */
    private final boolean markerRequired;

    /**
     * Lexer and parser limits.
     */
    @NotNull
    private final SyntaxLimits syntaxLimits;

    /**
     * Include and model limits.
     */
    @NotNull
    private final LoadLimits loadLimits;

    /**
     * Script evaluation limits retained for the runtime stage.
     */
    @NotNull
    private final ScriptLimits scriptLimits;

    /**
     * Maximum errors retained by the facade report.
     */
    private final int maxErrors;

    /**
     * Whether the file-system resolver follows links inside roots.
     */
    private final boolean followsLinks;

    /**
     * Explicit replacement for the default root-file jail.
     */
    @Nullable
    private final Path jail;

    /**
     * Additional allowed file-system roots in call order.
     */
    @NotNull
    private final List<Path> allowedRoots;

    /**
     * Live in-memory resolver members in call order.
     */
    @NotNull
    private final List<MemorySet> memorySets;

    /**
     * Class-path resolver members in call order.
     */
    @NotNull
    private final List<ClasspathMember> classpathMembers;

    /**
     * Immutable host symbol table without per-load environment values.
     */
    @NotNull
    private final XiniSymbols hostSymbols;

    /**
     * Environment names read once for every load.
     */
    @NotNull
    private final List<String> environmentNames;

    /**
     * Script policy whose ceiling is the fallback, with the executor factory of every load.
     */
    @NotNull
    private final ScriptHost scriptFallback;

    /**
     * Directory-specific script grants in call order.
     */
    @NotNull
    private final Map<Path, ScriptMode> directoryGrants;

    /**
     * Module-specific script grants in lexical order.
     */
    @NotNull
    private final SortedMap<String, ScriptMode> moduleGrants;

    /**
     * Host policy selecting source targets for persistent live writes.
     */
    @NotNull
    private final XiniWritePolicy writePolicy;

    /**
     * Whether refused override diagnostics are lowered by the facade.
     */
    private final boolean lenientOverrides;

    /**
     * Whether {@code getString} refuses a key declared with another type.
     *
     * @since 0.2.0
     */
    private final boolean strictStrings;

    /**
     * Executor that delivers change notifications, or null to deliver on the publishing thread.
     */
    @Nullable
    private final Executor listenerExecutor;

    /**
     * Options of saves that name none themselves.
     */
    @NotNull
    private final XiniSaveOptions saveOptions;

    /**
     * Quantity records the host registered.
     */
    @NotNull
    private final QuantityRecords quantityRecords;

    /**
     * Resolvers of the host, asked after every other resolver, in call order.
     */
    @NotNull
    private final List<ResourceResolver> hostResolvers;

    /**
     * Token of the host that cancels loads, reloads and saves.
     */
    @NotNull
    private final Cancellation hostCancellation;

    /**
     * Live changes every loaded configuration starts with, or {@code null} for an ordinary loader.
     */
    @Nullable
    private final HostChanges hostChanges;

    /**
     * Stores already validated, defensively copied settings.
     *
     * @param charset fallback charset
     * @param iniSectionSeparator separator or sentinel
     * @param forcedLevel forced root level or null
     * @param profile INI loader profile
     * @param markerRequired marker requirement
     * @param syntaxLimits syntax limits
     * @param loadLimits load limits
     * @param scriptLimits script limits
     * @param maxErrors error-report cap
     * @param followsLinks symbolic-link policy
     * @param jail replacement jail or null
     * @param allowedRoots additional file roots
     * @param memorySets live memory members
     * @param classpathMembers class-path members
     * @param hostSymbols immutable host symbols
     * @param environmentNames environment allow-list
     * @param scriptFallback script policy and executor factory
     * @param directoryGrants directory ceilings
     * @param moduleGrants module ceilings
     * @param writePolicy persistent live-write target policy
     * @param lenientOverrides override leniency flag
     * @param strictStrings strict string reads flag
     * @param listenerExecutor change-notification executor or null
     * @param saveOptions options of saves that name none themselves
     * @param quantityRecords quantity records the host registered
     * @param hostResolvers immutable resolvers of the host
     * @param hostCancellation token of the host
     * @param hostChanges live changes every loaded configuration starts with, or null
     * @throws NullPointerException if {@code writePolicy}, {@code saveOptions}, {@code quantityRecords},
     *                              {@code hostResolvers} or {@code hostCancellation} is {@code null}
     */
    private LoadSettings(@NotNull final Charset charset, final int iniSectionSeparator,
                         @Nullable final XiniLevel forcedLevel, @NotNull final XiniProfile profile,
                         final boolean markerRequired, @NotNull final SyntaxLimits syntaxLimits,
                         @NotNull final LoadLimits loadLimits, @NotNull final ScriptLimits scriptLimits,
                         final int maxErrors, final boolean followsLinks, @Nullable final Path jail,
                         @NotNull final List<Path> allowedRoots, @NotNull final List<MemorySet> memorySets,
                         @NotNull final List<ClasspathMember> classpathMembers,
                         @NotNull final XiniSymbols hostSymbols, @NotNull final List<String> environmentNames,
                         @NotNull final ScriptHost scriptFallback,
                         @NotNull final Map<Path, ScriptMode> directoryGrants,
                         @NotNull final SortedMap<String, ScriptMode> moduleGrants,
                         @NotNull final XiniWritePolicy writePolicy, final boolean lenientOverrides,
                         final boolean strictStrings,
                         @Nullable final Executor listenerExecutor,
                         @NotNull final XiniSaveOptions saveOptions,
                         @NotNull final QuantityRecords quantityRecords,
                         @NotNull final List<ResourceResolver> hostResolvers,
                         @NotNull final Cancellation hostCancellation,
                         @Nullable final HostChanges hostChanges) {
        this.charset = charset;
        this.iniSectionSeparator = iniSectionSeparator;
        this.forcedLevel = forcedLevel;
        this.profile = profile;
        this.markerRequired = markerRequired;
        this.syntaxLimits = syntaxLimits;
        this.loadLimits = loadLimits;
        this.scriptLimits = scriptLimits;
        this.maxErrors = maxErrors;
        this.followsLinks = followsLinks;
        this.jail = jail;
        this.allowedRoots = allowedRoots;
        this.memorySets = memorySets;
        this.classpathMembers = classpathMembers;
        this.hostSymbols = hostSymbols;
        this.environmentNames = environmentNames;
        this.scriptFallback = scriptFallback;
        this.directoryGrants = directoryGrants;
        this.moduleGrants = moduleGrants;
        this.writePolicy = Objects.requireNonNull(writePolicy, "writePolicy");
        this.lenientOverrides = lenientOverrides;
        this.strictStrings = strictStrings;
        this.listenerExecutor = listenerExecutor;
        this.saveOptions = Objects.requireNonNull(saveOptions, "saveOptions");
        this.quantityRecords = Objects.requireNonNull(quantityRecords, "quantityRecords");
        this.hostResolvers = Objects.requireNonNull(hostResolvers, "hostResolvers");
        this.hostCancellation = Objects.requireNonNull(hostCancellation, "hostCancellation");
        this.hostChanges = hostChanges;
    }

    /**
     * Returns the complete ordinary facade settings.
     *
     * @return a new immutable default setting value
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static LoadSettings defaults() {
        return new LoadSettings(StandardCharsets.UTF_8, XiniLoadOptions.NO_INI_SECTION_SEPARATOR, null,
                XiniProfile.INI_1, false, SyntaxLimits.defaults(), LoadLimits.defaults(), ScriptLimits.defaults(),
                100, true, null, List.of(), List.of(), List.of(), XiniSymbols.builder().build(), List.of(),
                ScriptHost.DEFAULT, Map.of(), Collections.emptySortedMap(), XiniWritePolicy.definingFile(), false,
                false, null, XiniSaveOptions.defaults(), QuantityRecords.empty(), List.of(), Cancellation.NONE, null);
    }

    /**
     * Returns the quantity records the host registered.
     *
     * @return immutable registrations in registration order
     */
    @NotNull
    public QuantityRecords quantityRecords() {
        return this.quantityRecords;
    }

    /**
     * Returns the resolvers of the host, which a load asks after every other resolver.
     *
     * @return immutable resolvers in call order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ResourceResolver> hostResolvers() {
        return this.hostResolvers;
    }

    /**
     * Returns the token of the host that cancels loads, reloads and saves.
     *
     * @return the token, {@link Cancellation#NONE} when the host set none
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation hostCancellation() {
        return this.hostCancellation;
    }

    /**
     * Returns the live changes every loaded configuration starts with.
     *
     * @return the changes, or {@code null} for an ordinary loader
     */
    @Nullable
    @Contract(pure = true)
    public HostChanges hostChanges() {
        return this.hostChanges;
    }

    /**
     * Returns a copy with the resolvers, the token and the live changes of the host, replacing earlier ones.
     *
     * @param resolvers resolvers of the host in call order
     * @param cancellation token of the host
     * @param changes live changes every loaded configuration starts with, or {@code null} for none
     * @return a new setting value
     * @throws NullPointerException if {@code resolvers}, a resolver or {@code cancellation} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public LoadSettings withHost(@NotNull final List<ResourceResolver> resolvers,
                                 @NotNull final Cancellation cancellation, @Nullable final HostChanges changes) {
        return new LoadSettings(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.writePolicy, this.lenientOverrides, this.strictStrings,
                this.listenerExecutor, this.saveOptions,
                this.quantityRecords, List.copyOf(Objects.requireNonNull(resolvers, "resolvers")),
                Objects.requireNonNull(cancellation, "cancellation"), changes);
    }

    /**
     * Returns a copy with one more quantity record.
     *
     * @param record validated pair of quantity type name and record
     * @return a new setting value
     * @throws NullPointerException if {@code record} is {@code null}
     * @throws IllegalArgumentException if its name or its class is registered already, or 1,024 records are
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withQuantityRecord(@NotNull final QuantityRecord<?> record) {
        return new LoadSettings(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.writePolicy, this.lenientOverrides, this.strictStrings,
                this.listenerExecutor, this.saveOptions,
                this.quantityRecords.with(Objects.requireNonNull(record, "record")), this.hostResolvers,
                this.hostCancellation, this.hostChanges);
    }

    /**
     * Returns the charset used without a byte-order mark.
     *
     * @return configured charset
     */
    @NotNull
    @Contract(pure = true)
    public Charset charset() {
        return this.charset;
    }

    /**
     * Returns the INI section separator.
     *
     * @return separator code point, or {@code -1} for opaque section names
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Character.MAX_CODE_POINT) int iniSectionSeparator() {
        return this.iniSectionSeparator;
    }

    /**
     * Returns the host-forced root language level.
     *
     * @return forced level or null for automatic detection
     */
    @Nullable
    @Contract(pure = true)
    public XiniLevel forcedLevel() {
        return this.forcedLevel;
    }

    /**
     * Returns the INI loader profile.
     *
     * @return configured profile
     */
    @NotNull
    @Contract(pure = true)
    public XiniProfile profile() {
        return this.profile;
    }

    /**
     * Reports whether an extension-selected XINI file requires a marker.
     *
     * @return marker requirement
     */
    @Contract(pure = true)
    public boolean markerRequired() {
        return this.markerRequired;
    }

    /**
     * Returns the lexer and parser limits.
     *
     * @return configured syntax limits
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxLimits syntaxLimits() {
        return this.syntaxLimits;
    }

    /**
     * Returns include and model limits.
     *
     * @return configured load limits
     */
    @NotNull
    @Contract(pure = true)
    public LoadLimits loadLimits() {
        return this.loadLimits;
    }

    /**
     * Returns per-evaluation script limits.
     *
     * @return configured script limits
     */
    @NotNull
    @Contract(pure = true)
    public ScriptLimits scriptLimits() {
        return this.scriptLimits;
    }

    /**
     * Returns the load-report error cap.
     *
     * @return configured positive cap
     */
    @Contract(pure = true)
    public @Range(from = 1, to = 100_000) int maxErrors() {
        return this.maxErrors;
    }

    /**
     * Reports whether symbolic links inside roots may be followed.
     *
     * @return configured link policy
     */
    @Contract(pure = true)
    public boolean followsLinks() {
        return this.followsLinks;
    }

    /**
     * Returns the explicit replacement jail.
     *
     * @return absolute normalized jail, or null for the root file's real parent
     */
    @Nullable
    @Contract(pure = true)
    public Path jail() {
        return this.jail;
    }

    /**
     * Returns additional roots in first-grant order.
     *
     * @return immutable root list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Path> allowedRoots() {
        return this.allowedRoots;
    }

    /**
     * Returns live memory suppliers in resolver precedence order.
     *
     * @return immutable supplier list
     */
    @NotNull
    public @Unmodifiable List<Function<? super String, byte @Nullable []>> memorySets() {
        return this.memorySets(Cancellation.NONE);
    }

    /**
     * Returns live memory suppliers while observing cancellation for every member.
     *
     * @param cancellation cooperative cancellation token
     * @return immutable supplier list
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public @Unmodifiable List<Function<? super String, byte @Nullable []>> memorySets(
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Function<? super String, byte @Nullable []>> result = new ArrayList<>(this.memorySets.size());
        for (final MemorySet set : this.memorySets) {
            cancellation.checkCancelled();
            result.add(set.files());
        }
        return List.copyOf(result);
    }

    /**
     * Returns class-path members in resolver precedence order.
     *
     * @return immutable member list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ClasspathMember> classpathMembers() {
        return this.classpathMembers;
    }

    /**
     * Returns host symbols before per-load environment values are overlaid.
     *
     * @return immutable host symbol table
     */
    @NotNull
    @Contract(pure = true)
    public XiniSymbols hostSymbols() {
        return this.hostSymbols;
    }

    /**
     * Returns explicitly allowed environment names in first-call order.
     *
     * @return immutable name list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> environmentNames() {
        return this.environmentNames;
    }

    /**
     * Returns the fallback host script ceiling.
     *
     * @return configured fallback mode
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode scriptFallback() {
        return this.scriptFallback.ceiling();
    }

    /**
     * Returns the script policy and the executor factory of the host.
     *
     * @return the policy, whose ceiling is the fallback, and the factory of every load
     */
    @NotNull
    @Contract(pure = true)
    public ScriptHost scriptHost() {
        return this.scriptFallback;
    }

    /**
     * Returns directory grants in call order.
     *
     * @return immutable absolute-path map
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Map<Path, ScriptMode> directoryGrants() {
        return this.directoryGrants;
    }

    /**
     * Returns module grants in lexical name order.
     *
     * @return immutable sorted grant map
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SortedMap<String, ScriptMode> moduleGrants() {
        return this.moduleGrants;
    }

    /**
     * Returns the host policy used to select persistent live-write targets.
     *
     * @return configured immutable or host-owned policy
     */
    @NotNull
    @Contract(pure = true)
    public XiniWritePolicy writePolicy() {
        return this.writePolicy;
    }

    /**
     * Reports whether refused override errors are lowered to warnings.
     *
     * @return configured leniency flag
     */
    @Contract(pure = true)
    public boolean lenientOverrides() {
        return this.lenientOverrides;
    }

    /**
     * Returns the executor that delivers change notifications.
     *
     * @return configured executor, or null to deliver on the publishing thread
     */
    @Nullable
    @Contract(pure = true)
    public Executor listenerExecutor() {
        return this.listenerExecutor;
    }

    /**
     * Returns the options of saves that name none themselves.
     *
     * @return immutable save options
     */
    @NotNull
    @Contract(pure = true)
    public XiniSaveOptions saveOptions() {
        return this.saveOptions;
    }

    /**
     * Returns the public file sets behind the live memory members.
     *
     * @return immutable owners in resolver order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Object> memoryOwners() {
        final List<Object> owners = new ArrayList<>(this.memorySets.size());
        for (final MemorySet set : this.memorySets) {
            owners.add(set.owner);
        }
        return List.copyOf(owners);
    }

    /**
     * Returns a copy with another fallback charset.
     *
     * @param charset fallback charset
     * @return a new immutable setting value
     * @throws NullPointerException if {@code charset} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withCharset(@NotNull final Charset charset) {
        return this.copy(Objects.requireNonNull(charset, "charset"), this.iniSectionSeparator, this.forcedLevel,
                this.profile, this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits,
                this.maxErrors, this.followsLinks, this.jail, this.allowedRoots, this.memorySets,
                this.classpathMembers, this.hostSymbols, this.environmentNames, this.scriptFallback,
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy with a model-validated INI section separator.
     *
     * @param codePoint visible Unicode scalar separator
     * @return a new immutable setting value
     * @throws IllegalArgumentException if the model refuses {@code codePoint}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withIniSectionSeparator(
            @Range(from = 0, to = Character.MAX_CODE_POINT) final int codePoint) {
        PROBE.withIniSectionSeparator(codePoint);
        return this.copy(this.charset, codePoint, this.forcedLevel, this.profile, this.markerRequired,
                this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors, this.followsLinks,
                this.jail, this.allowedRoots, this.memorySets, this.classpathMembers, this.hostSymbols,
                this.environmentNames, this.scriptFallback, this.directoryGrants, this.moduleGrants,
                this.lenientOverrides);
    }

    /**
     * Returns a copy with another forced root level.
     *
     * @param level non-null forced level
     * @return a new immutable setting value
     * @throws NullPointerException if {@code level} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withForcedLevel(@NotNull final XiniLevel level) {
        return this.copy(this.charset, this.iniSectionSeparator, Objects.requireNonNull(level, "level"), this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy with another INI loader profile.
     *
     * @param profile non-null profile
     * @return a new immutable setting value
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withProfile(@NotNull final XiniProfile profile) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel,
                Objects.requireNonNull(profile, "profile"), this.markerRequired, this.syntaxLimits, this.loadLimits,
                this.scriptLimits, this.maxErrors, this.followsLinks, this.jail, this.allowedRoots, this.memorySets,
                this.classpathMembers, this.hostSymbols, this.environmentNames, this.scriptFallback,
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy selecting the version-marker requirement.
     *
     * @param required whether extension-selected XINI files require a marker
     * @return a new immutable setting value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withMarkerRequired(final boolean required) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile, required,
                this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors, this.followsLinks,
                this.jail, this.allowedRoots, this.memorySets, this.classpathMembers, this.hostSymbols,
                this.environmentNames, this.scriptFallback, this.directoryGrants, this.moduleGrants,
                this.lenientOverrides);
    }

    /**
     * Returns a copy replacing every facade limit and the symbolic-link policy.
     *
     * @param syntax syntax limits
     * @param load load limits
     * @param script script limits
     * @param errors positive error-report cap
     * @param followLinks whether links inside roots are followed
     * @return a new immutable setting value
     * @throws NullPointerException if a limit value is {@code null}
     * @throws IllegalArgumentException if {@code errors} is outside {@code [1, 100000]}
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public LoadSettings withLimits(@NotNull final SyntaxLimits syntax, @NotNull final LoadLimits load,
                                   @NotNull final ScriptLimits script,
                                   @Range(from = 1, to = 100_000) final int errors, final boolean followLinks) {
        Objects.requireNonNull(syntax, "syntax");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(script, "script");
        if (errors < 1 || errors > 100_000) {
            throw new IllegalArgumentException("maxErrors must be in [1, 100000]: " + errors);
        }
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, syntax, load, script, errors, followLinks, this.jail, this.allowedRoots,
                this.memorySets, this.classpathMembers, this.hostSymbols, this.environmentNames, this.scriptFallback,
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy with an explicit jail replacing the root file's parent.
     *
     * @param directory default-file-system directory spelling
     * @return a new immutable setting value
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withJail(@NotNull final Path directory) {
        final Path normalized = normalizeDirectory(directory);
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, normalized, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy adding one allowed root unless its normalized spelling is already present.
     *
     * @param directory default-file-system directory spelling
     * @return a new immutable setting value
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withAllowedRoot(@NotNull final Path directory) {
        final Path normalized = normalizeDirectory(directory);
        if (this.allowedRoots.contains(normalized)) {
            return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                    this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                    this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                    this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                    this.moduleGrants, this.lenientOverrides);
        }
        final List<Path> copied = new ArrayList<>(this.allowedRoots);
        copied.add(normalized);
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, List.copyOf(copied), this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy adding one live memory member unless its owner was already added.
     *
     * @param owner identity token of the public memory set
     * @param files live byte supplier
     * @return a new immutable setting value
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public LoadSettings withMemorySet(@NotNull final Object owner,
                                      @NotNull final Function<? super String, byte @Nullable []> files) {
        final MemorySet member = new MemorySet(Objects.requireNonNull(owner, "owner"),
                Objects.requireNonNull(files, "files"));
        if (this.memorySets.contains(member)) {
            return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                    this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                    this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                    this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                    this.moduleGrants, this.lenientOverrides);
        }
        final List<MemorySet> copied = new ArrayList<>(this.memorySets);
        copied.add(member);
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, List.copyOf(copied), this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy adding one class-path member unless an identical member is already present.
     *
     * @param member validated member
     * @return a new immutable setting value
     * @throws NullPointerException if {@code member} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withClasspathMember(@NotNull final ClasspathMember member) {
        Objects.requireNonNull(member, "member");
        if (this.classpathMembers.contains(member)) {
            return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                    this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                    this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                    this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                    this.moduleGrants, this.lenientOverrides);
        }
        final List<ClasspathMember> copied = new ArrayList<>(this.classpathMembers);
        copied.add(member);
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, List.copyOf(copied),
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy with another immutable host symbol table.
     *
     * @param symbols host symbols and override grants
     * @return a new immutable setting value
     * @throws NullPointerException if {@code symbols} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withHostSymbols(@NotNull final XiniSymbols symbols) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                Objects.requireNonNull(symbols, "symbols"), this.environmentNames, this.scriptFallback,
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy appending validated environment names while preserving first position.
     *
     * @param names validated symbol names
     * @return a new immutable setting value
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withEnvironmentNames(@NotNull final List<String> names) {
        Objects.requireNonNull(names, "names");
        final LinkedHashSet<String> union = new LinkedHashSet<>(this.environmentNames);
        for (int index = 0; index < names.size(); index++) {
            union.add(Objects.requireNonNull(names.get(index), "names[" + index + ']'));
        }
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, List.copyOf(union), this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy whose script policy is the one of a mode without grants, replacing an earlier policy.
     *
     * @param fallback mode used outside directory grants
     * @return a new immutable setting value
     * @throws NullPointerException if {@code fallback} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withScriptFallback(@NotNull final ScriptMode fallback) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames,
                this.scriptFallback.withMode(Objects.requireNonNull(fallback, "fallback")),
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy with another script policy, whose ceiling becomes the fallback.
     *
     * @param policy policy of the host
     * @return a new immutable setting value
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withScriptPolicy(@NotNull final ScriptPolicy policy) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback.withPolicy(policy),
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy with another factory of the executor of every load.
     *
     * @param factory executor factory of the host
     * @return a new immutable setting value
     * @throws NullPointerException if {@code factory} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withExecutorFactory(@NotNull final ScriptExecutorFactory factory) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback.withFactory(factory),
                this.directoryGrants, this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Returns a copy whose script policy is the one the executor factory decides, if it decides one.
     *
     * @return this value when the factory names no policy or its policy is already in place, otherwise a new value
     * @throws IllegalStateException if a policy was stated as well and grants something else than the factory's
     * @see ScriptHost#adopt()
     */
    @NotNull
    @Contract(pure = true)
    public LoadSettings withAdoptedScriptPolicy() {
        final ScriptHost adopted = this.scriptFallback.adopt();
        if (adopted == this.scriptFallback) {
            return this;
        }
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, adopted, this.directoryGrants, this.moduleGrants,
                this.lenientOverrides);
    }

    /**
     * Returns a copy adding or replacing one directory script grant.
     *
     * @param directory default-file-system directory spelling
     * @param ceiling ceiling below the directory
     * @return a new immutable setting value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system or a distinct grant exceeds 1,024
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public LoadSettings withDirectoryGrant(@NotNull final Path directory, @NotNull final ScriptMode ceiling) {
        final Path normalized = normalizeDirectory(directory);
        Objects.requireNonNull(ceiling, "ceiling");
        if (!this.directoryGrants.containsKey(normalized)
                && this.directoryGrants.size() == ScriptCeiling.MAX_GRANTS) {
            throw new IllegalArgumentException("more than 1024 script grants");
        }
        final Map<Path, ScriptMode> copied = new LinkedHashMap<>(this.directoryGrants);
        copied.put(normalized, ceiling);
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback,
                Collections.unmodifiableMap(copied), this.moduleGrants, this.lenientOverrides);
    }

    /**
     * Reads the name of a module that a script grant names. The name may be one of the standard library, such as
     * {@code xini.checks}, so that a host can lower the mode of a library module.
     *
     * @param text the name as the host wrote it
     * @return the name
     * @throws IllegalArgumentException if the text is no module name
     * @since 0.2.0
     */
    @NotNull
    private static ModuleName grantedModule(@NotNull final String text) {
        final ModuleName name = ModuleName.lookup(text);
        return name != null ? name : ModuleName.of(text);
    }

    /**
     * Returns a copy adding or replacing one module-claim script grant.
     *
     * @param module module name text
     * @param ceiling maximum mode for the files of the module
     * @return a new immutable setting value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is invalid or a distinct grant exceeds 1,024
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public LoadSettings withModuleGrant(@NotNull final String module, @NotNull final ScriptMode ceiling) {
        final ModuleName name = grantedModule(Objects.requireNonNull(module, "module"));
        Objects.requireNonNull(ceiling, "ceiling");
        if (!this.moduleGrants.containsKey(name.text()) && this.moduleGrants.size() == ScriptCeiling.MAX_GRANTS) {
            throw new IllegalArgumentException("more than 1024 script grants");
        }
        final SortedMap<String, ScriptMode> copied = new TreeMap<>(this.moduleGrants);
        copied.put(name.text(), ceiling);
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                Collections.unmodifiableSortedMap(copied), this.lenientOverrides);
    }

    /**
     * Returns a copy with another persistent live-write target policy.
     *
     * @param policy host policy
     * @return a new immutable setting value
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withWritePolicy(@NotNull final XiniWritePolicy policy) {
        return new LoadSettings(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, Objects.requireNonNull(policy, "policy"), this.lenientOverrides,
                this.strictStrings,
                this.listenerExecutor, this.saveOptions, this.quantityRecords, this.hostResolvers,
                this.hostCancellation, this.hostChanges);
    }

    /**
     * Returns a copy that delivers change notifications through an executor.
     *
     * @param executor executor for delivery tasks
     * @return a new immutable setting value
     * @throws NullPointerException if {@code executor} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withListenerExecutor(@NotNull final Executor executor) {
        return new LoadSettings(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.writePolicy, this.lenientOverrides, this.strictStrings,
                Objects.requireNonNull(executor, "executor"), this.saveOptions, this.quantityRecords,
                this.hostResolvers, this.hostCancellation, this.hostChanges);
    }

    /**
     * Returns a copy selecting the options of saves that name none themselves.
     *
     * @param options save options
     * @return a new immutable setting value
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withSaveOptions(@NotNull final XiniSaveOptions options) {
        return new LoadSettings(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.writePolicy, this.lenientOverrides, this.strictStrings,
                this.listenerExecutor,
                Objects.requireNonNull(options, "options"), this.quantityRecords, this.hostResolvers,
                this.hostCancellation, this.hostChanges);
    }

    /**
     * Reports whether {@code getString} refuses a key declared with another type.
     *
     * @return the strict string reads flag
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean strictStrings() {
        return this.strictStrings;
    }

    /**
     * Returns a copy whose {@code getString} refuses a key declared with another type.
     *
     * @return a new immutable setting value
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public LoadSettings withStrictStrings() {
        return new LoadSettings(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, this.writePolicy, this.lenientOverrides, true, this.listenerExecutor,
                this.saveOptions, this.quantityRecords, this.hostResolvers, this.hostCancellation, this.hostChanges);
    }

    /**
     * Returns a copy selecting facade override leniency.
     *
     * @param lenient whether refused override errors are warnings
     * @return a new immutable setting value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadSettings withLenientOverrides(final boolean lenient) {
        return this.copy(this.charset, this.iniSectionSeparator, this.forcedLevel, this.profile,
                this.markerRequired, this.syntaxLimits, this.loadLimits, this.scriptLimits, this.maxErrors,
                this.followsLinks, this.jail, this.allowedRoots, this.memorySets, this.classpathMembers,
                this.hostSymbols, this.environmentNames, this.scriptFallback, this.directoryGrants,
                this.moduleGrants, lenient);
    }

    /**
     * Builds the script ceiling after resolving every directory spelling for the current load.
     *
     * @param real function returning the current real or normalized path
     * @return a new immutable script ceiling
     * @throws NullPointerException if {@code real} or one of its results is {@code null}
     */
    @NotNull
    public ScriptCeiling ceiling(@NotNull final Function<Path, Path> real) {
        return this.ceiling(real, Cancellation.NONE);
    }

    /**
     * Builds the script ceiling while observing cancellation for every configured grant.
     *
     * @param real function returning the current real or normalized path
     * @param cancellation cooperative cancellation token
     * @return a new immutable script ceiling
     * @throws NullPointerException if a reference argument or one of {@code real}'s results is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public ScriptCeiling ceiling(@NotNull final Function<Path, Path> real,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(real, "real");
        Objects.requireNonNull(cancellation, "cancellation");
        ScriptCeiling result = ScriptCeiling.of(this.scriptFallback.ceiling());
        for (final Map.Entry<String, ScriptMode> grant : this.moduleGrants.entrySet()) {
            cancellation.checkCancelled();
            result = result.withModule(grantedModule(grant.getKey()), grant.getValue());
        }
        for (final Map.Entry<Path, ScriptMode> grant : this.directoryGrants.entrySet()) {
            cancellation.checkCancelled();
            final Path directory = Objects.requireNonNull(real.apply(grant.getKey()), "real result");
            result = result.withBelow(ResourceId.file(directory), grant.getValue());
        }
        return result;
    }

    /**
     * Creates a value with every supplied component and no further normalization.
     *
     * @param charset fallback charset
     * @param separator INI separator
     * @param level forced level or null
     * @param profile INI profile
     * @param marker marker requirement
     * @param syntax syntax limits
     * @param load load limits
     * @param script script limits
     * @param errors report cap
     * @param links symbolic-link policy
     * @param jail explicit jail or null
     * @param roots allowed roots
     * @param memory memory members
     * @param classpath class-path members
     * @param symbols host symbols
     * @param environment environment names
     * @param fallback script policy and executor factory
     * @param directories directory grants
     * @param modules module grants
     * @param lenient override leniency
     * @return a new immutable setting value
     */
    @NotNull
    private LoadSettings copy(@NotNull final Charset charset, final int separator, @Nullable final XiniLevel level,
                              @NotNull final XiniProfile profile, final boolean marker,
                              @NotNull final SyntaxLimits syntax, @NotNull final LoadLimits load,
                              @NotNull final ScriptLimits script, final int errors, final boolean links,
                              @Nullable final Path jail, @NotNull final List<Path> roots,
                              @NotNull final List<MemorySet> memory,
                              @NotNull final List<ClasspathMember> classpath, @NotNull final XiniSymbols symbols,
                              @NotNull final List<String> environment, @NotNull final ScriptHost fallback,
                              @NotNull final Map<Path, ScriptMode> directories,
                              @NotNull final SortedMap<String, ScriptMode> modules, final boolean lenient) {
        return new LoadSettings(charset, separator, level, profile, marker, syntax, load, script, errors, links,
                jail, roots, memory, classpath, symbols, environment, fallback, directories, modules,
                this.writePolicy, lenient, this.strictStrings, this.listenerExecutor, this.saveOptions,
                this.quantityRecords, this.hostResolvers, this.hostCancellation, this.hostChanges);
    }

    /**
     * Makes one directory path absolute and validates its file system without touching the file system.
     *
     * @param directory candidate directory
     * @return absolute normalized spelling
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    private static Path normalizeDirectory(@NotNull final Path directory) {
        Objects.requireNonNull(directory, "directory");
        if (!directory.getFileSystem().equals(FileSystems.getDefault())) {
            throw new IllegalArgumentException("the directory does not belong to the default file system");
        }
        return directory.toAbsolutePath().normalize();
    }

    /**
     * Compares every immutable loader setting structurally, and the listener executor and the host token by identity.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LoadSettings that
                && this.iniSectionSeparator == that.iniSectionSeparator && this.markerRequired == that.markerRequired
                && this.maxErrors == that.maxErrors && this.followsLinks == that.followsLinks
                && this.listenerExecutor == that.listenerExecutor
                && this.saveOptions.equals(that.saveOptions)
                && this.quantityRecords.equals(that.quantityRecords)
                && this.hostResolvers.equals(that.hostResolvers)
                && this.hostCancellation == that.hostCancellation
                && Objects.equals(this.hostChanges, that.hostChanges)
                && this.lenientOverrides == that.lenientOverrides && this.strictStrings == that.strictStrings
                && this.charset.equals(that.charset)
                && this.forcedLevel == that.forcedLevel && this.profile == that.profile
                && this.syntaxLimits.equals(that.syntaxLimits) && this.loadLimits.equals(that.loadLimits)
                && this.scriptLimits.equals(that.scriptLimits) && Objects.equals(this.jail, that.jail)
                && this.allowedRoots.equals(that.allowedRoots) && this.memorySets.equals(that.memorySets)
                && this.classpathMembers.equals(that.classpathMembers) && this.hostSymbols.equals(that.hostSymbols)
                && this.environmentNames.equals(that.environmentNames)
                && this.scriptFallback.equals(that.scriptFallback)
                && this.directoryGrants.equals(that.directoryGrants) && this.moduleGrants.equals(that.moduleGrants)
                && this.writePolicy.toString().equals(that.writePolicy.toString()));
    }

    /**
     * Hashes every setting without object-identity or enum-identity hashes.
     *
     * <p>An executor, a host resolver and a host token have no stable hash, so only their presence or number counts.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.charset.name().hashCode();
        result = 31 * result + this.iniSectionSeparator;
        result = 31 * result + (this.forcedLevel == null ? 0 : this.forcedLevel.name().hashCode());
        result = 31 * result + this.profile.id().hashCode();
        result = 31 * result + Boolean.hashCode(this.markerRequired);
        result = 31 * result + this.syntaxLimits.hashCode();
        result = 31 * result + this.loadLimits.hashCode();
        result = 31 * result + this.scriptLimits.hashCode();
        result = 31 * result + this.maxErrors;
        result = 31 * result + Boolean.hashCode(this.followsLinks);
        result = 31 * result + Objects.hashCode(this.jail);
        result = 31 * result + this.allowedRoots.hashCode();
        result = 31 * result + this.memorySets.hashCode();
        result = 31 * result + this.classpathMembers.hashCode();
        result = 31 * result + this.hostSymbols.hashCode();
        result = 31 * result + this.environmentNames.hashCode();
        result = 31 * result + this.scriptFallback.hashCode();
        result = 31 * result + grantHash(this.directoryGrants);
        result = 31 * result + grantHash(this.moduleGrants);
        result = 31 * result + this.writePolicy.toString().hashCode();
        result = 31 * result + Boolean.hashCode(this.lenientOverrides);
        result = 31 * result + Boolean.hashCode(this.strictStrings);
        result = 31 * result + Boolean.hashCode(this.listenerExecutor != null);
        result = 31 * result + this.quantityRecords.hashCode();
        result = 31 * result + this.hostResolvers.size();
        result = 31 * result + Boolean.hashCode(this.hostCancellation != Cancellation.NONE);
        result = 31 * result + Objects.hashCode(this.hostChanges);
        return 31 * result + this.saveOptions.hashCode();
    }

    /**
     * Hashes a grant map as an order-independent map while avoiding enum identity hashes.
     *
     * @param grants path or module keys mapped to modes
     * @return deterministic map hash
     */
    private static int grantHash(@NotNull final Map<?, ScriptMode> grants) {
        int result = 0;
        for (final Map.Entry<?, ScriptMode> entry : grants.entrySet()) {
            result += 31 * entry.getKey().hashCode() + entry.getValue().keyword().hashCode();
        }
        return result;
    }

    /**
     * Returns settings without source content, symbol values, or environment values.
     *
     * @return bounded stable setting summary
     */
    @NotNull
    @Override
    public String toString() {
        final String separator = this.iniSectionSeparator < 0 ? "none"
                : String.format(Locale.ROOT, "U+%04X", this.iniSectionSeparator);
        final String level = this.forcedLevel == null ? "auto" : this.forcedLevel.name().toLowerCase(Locale.ROOT);
        return "charset=" + this.charset.name() + ", iniSectionSeparator=" + separator + ", level=" + level
                + ", profile=" + this.profile.name() + ", markerRequired=" + this.markerRequired
                + ", roots=" + pathSummary() + ", resources=" + this.classpathMembers.size()
                + ", memorySets=" + this.memorySets.size() + ", symbols=" + this.hostSymbols.size()
                + ", environment=" + nameSummary(this.environmentNames) + ", scripts="
                + this.scriptFallback + ", scriptsBelow=" + this.directoryGrants.size()
                + ", scriptsForModule=" + this.moduleGrants.size() + ", writePolicy=" + this.writePolicy
                + ", lenientOverrides=" + this.lenientOverrides + ", strictStrings=" + this.strictStrings
                + ", listenerExecutor="
                + (this.listenerExecutor == null ? "delivering thread" : "custom")
                + ", saveOptions=" + this.saveOptions + ", quantityRecords=" + this.quantityRecords.all().size()
                + ", hostResolvers=" + this.hostResolvers.size() + ", hostCancellation="
                + (this.hostCancellation == Cancellation.NONE ? "none" : "set")
                + (this.hostChanges == null ? "" : ", hostChanges=" + this.hostChanges)
                + ", limits=["
                + this.syntaxLimits + ", " + this.loadLimits + ", "
                + this.scriptLimits + ", maxErrors=" + this.maxErrors + ']';
    }

    /**
     * Produces a bounded summary of the replacement jail and first additional roots.
     *
     * @return one-line path summary
     */
    @NotNull
    private String pathSummary() {
        final List<String> names = new ArrayList<>();
        if (this.jail != null) {
            names.add(Bounded.tail(Bounded.oneLine(this.jail.toString())));
        }
        for (int index = 0; index < this.allowedRoots.size() && names.size() < 4; index++) {
            names.add(Bounded.tail(Bounded.oneLine(this.allowedRoots.get(index).toString())));
        }
        if (this.allowedRoots.size() + (this.jail == null ? 0 : 1) > names.size()) {
            names.add("...");
        }
        return names.toString();
    }

    /**
     * Produces a bounded summary of allowed names without any corresponding values.
     *
     * @param names ordered name list
     * @return at most four names and an omission marker
     */
    @NotNull
    private static String nameSummary(@NotNull final List<String> names) {
        final List<String> shown = new ArrayList<>();
        for (int index = 0; index < names.size() && index < 4; index++) {
            shown.add(Bounded.head(Bounded.oneLine(names.get(index))));
        }
        if (names.size() > shown.size()) {
            shown.add("...");
        }
        return shown.toString();
    }

    /**
     * Couples a public memory-set identity with its resolver function.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MemorySet {

        /**
         * Public file-set object used only for identity equality.
         */
        @NotNull
        private final Object owner;

        /**
         * Live resolver function for this owner.
         */
        @NotNull
        private final Function<? super String, byte @Nullable []> files;

        /**
         * Stores one identity/function pair.
         *
         * @param owner public file-set identity
         * @param files live byte supplier
         */
        private MemorySet(@NotNull final Object owner,
                          @NotNull final Function<? super String, byte @Nullable []> files) {
            this.owner = owner;
            this.files = files;
        }

        /**
         * Returns the live byte supplier.
         *
         * @return supplier retained for resolver construction
         */
        @NotNull
        private Function<? super String, byte @Nullable []> files() {
            return this.files;
        }

        /**
         * Compares public file-set owners by identity.
         *
         * @param other candidate value
         * @return whether both members wrap the identical set
         */
        @Override
        @SuppressWarnings("ReferenceEquality")
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final MemorySet that && this.owner == that.owner);
        }

        /**
         * Uses the stable owner class name instead of an identity hash.
         *
         * @return deterministic hash consistent with equality
         */
        @Override
        public int hashCode() {
            return this.owner.getClass().getName().hashCode();
        }
    }
}
