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

package de.splatgames.aether.xini.internal.load;

import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.host.XiniHostOptions;
import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.audit.DocumentationRun;
import de.splatgames.aether.xini.internal.bridge.Cancellations;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.script.ImageSettings;
import de.splatgames.aether.xini.internal.session.ClasspathMember;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.state.HostChanges;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLintLevel;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Implements the mutable, thread-confined loader builder over immutable setting copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoaderBuilder implements XiniLoader.Builder {

    /**
     * Current immutable non-symbol setting value.
     */
    @NotNull
    private LoadSettings settings;

    /**
     * Optional typed schema copied independently of model settings.
     */
    @Nullable
    private XiniSchema schema;

    /**
     * Unknown-key handling copied independently of model settings.
     */
    @NotNull
    private UnknownKeys unknownKeys;

    /**
     * Whether and how loads check the documentation of their files.
     *
     * @since 0.2.0
     */
    @NotNull
    private DocumentationRun documentation;

    /**
     * Mutable host symbols kept separate so repeated definitions remain linearithmic rather than quadratic.
     */
    @NotNull
    private XiniSymbols.Builder symbols;

    /**
     * Creates a builder with defaults.
     */
    public LoaderBuilder() {
        this(LoadSettings.defaults(), null, UnknownKeys.ALLOW);
    }

    /**
     * Creates a builder preset from a loader.
     *
     * @param settings immutable settings to retain
     * @param schema optional schema, or {@code null}
     * @param unknownKeys unknown-key handling retained with the schema
     * @throws NullPointerException if {@code settings} or {@code unknownKeys} is {@code null}
     */
    public LoaderBuilder(@NotNull final LoadSettings settings, @Nullable final XiniSchema schema,
                  @NotNull final UnknownKeys unknownKeys) {
        this(settings, schema, unknownKeys, DocumentationRun.OFF);
    }

    /**
     * Creates a builder preset from a loader that may check documentation.
     *
     * @param settings immutable settings to retain
     * @param schema optional schema, or {@code null}
     * @param unknownKeys unknown-key handling retained with the schema
     * @param documentation whether and how loads check the documentation of their files
     * @throws NullPointerException if {@code settings} or {@code unknownKeys} is {@code null}
     * @since 0.2.0
     */
    public LoaderBuilder(@NotNull final LoadSettings settings, @Nullable final XiniSchema schema,
                         @NotNull final UnknownKeys unknownKeys, @NotNull final DocumentationRun documentation) {
        this.documentation = Objects.requireNonNull(documentation, "documentation");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.schema = schema;
        this.unknownKeys = Objects.requireNonNull(unknownKeys, "unknownKeys");
        this.symbols = this.settings.hostSymbols().toBuilder();
    }

    /**
     * Forces the root source's language level.
     *
     * @param level forced root level
     * @return this builder
     * @throws NullPointerException if {@code level} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder level(@NotNull final XiniLevel level) {
        this.settings = this.settings.withForcedLevel(Objects.requireNonNull(level, "level"));
        return this;
    }

    /**
     * Selects the marker requirement.
     *
     * @param required whether an extension-selected XINI file requires a marker
     * @return this builder
     */
    @NotNull
    @Override
    public XiniLoader.Builder requireVersionMarker(final boolean required) {
        this.settings = this.settings.withMarkerRequired(required);
        return this;
    }

    /**
     * Selects the INI compatibility profile.
     *
     * @param profile INI profile
     * @return this builder
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder profile(@NotNull final XiniProfile profile) {
        this.settings = this.settings.withProfile(Objects.requireNonNull(profile, "profile"));
        return this;
    }

    /**
     * Selects and validates an INI section separator immediately.
     *
     * @param separator visible separator
     * @return this builder
     * @throws IllegalArgumentException if the model refuses the character
     */
    @NotNull
    @Override
    public XiniLoader.Builder iniSectionSeparator(final char separator) {
        this.settings = this.settings.withIniSectionSeparator(separator);
        return this;
    }

    /**
     * Selects the fallback charset.
     *
     * @param charset fallback charset
     * @return this builder
     * @throws NullPointerException if {@code charset} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder charset(@NotNull final Charset charset) {
        this.settings = this.settings.withCharset(Objects.requireNonNull(charset, "charset"));
        return this;
    }

    /**
     * Replaces the file-system jail.
     *
     * @param directory replacement jail
     * @return this builder
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Override
    public XiniLoader.Builder root(@NotNull final Path directory) {
        this.settings = this.settings.withJail(Objects.requireNonNull(directory, "directory"));
        return this;
    }

    /**
     * Adds an allowed file-system root.
     *
     * @param directory additional root
     * @return this builder
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Override
    public XiniLoader.Builder allowRoot(@NotNull final Path directory) {
        this.settings = this.settings.withAllowedRoot(Objects.requireNonNull(directory, "directory"));
        return this;
    }

    /**
     * Adds one anchor-based class-path member.
     *
     * @param anchor resource anchor
     * @return this builder
     * @throws NullPointerException if {@code anchor} is {@code null}
     * @throws IllegalArgumentException if the anchor is primitive or an array
     */
    @NotNull
    @Override
    public XiniLoader.Builder resources(@NotNull final Class<?> anchor) {
        final ClasspathMember member = ClasspathMember.anchor(Objects.requireNonNull(anchor, "anchor"));
        this.settings = this.settings.withClasspathMember(member);
        return this;
    }

    /**
     * Adds one explicit-loader class-path member.
     *
     * @param loader resource loader
     * @param prefix member prefix
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the prefix is malformed
     */
    @NotNull
    @Override
    public XiniLoader.Builder resources(@NotNull final ClassLoader loader, @NotNull final String prefix) {
        final ClasspathMember member = ClasspathMember.loader(Objects.requireNonNull(loader, "loader"),
                Objects.requireNonNull(prefix, "prefix"));
        this.settings = this.settings.withClasspathMember(member);
        return this;
    }

    /**
     * Adds one live in-memory resolver member.
     *
     * @param files live file set
     * @return this builder
     * @throws NullPointerException if {@code files} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder files(@NotNull final XiniMemoryFiles files) {
        Objects.requireNonNull(files, "files");
        this.settings = this.settings.withMemorySet(files, name -> LoadResults.stored(files, name));
        return this;
    }

    /**
     * Replaces the complete facade limit set.
     *
     * @param limits complete limits
     * @return this builder
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder limits(@NotNull final XiniLimits limits) {
        Objects.requireNonNull(limits, "limits");
        this.settings = this.settings.withLimits(limits.syntax(), limits.load(), limits.script(), limits.maxErrors(),
                LoadResults.followsSymbolicLinks(limits));
        return this;
    }

    /**
     * Defines a true host symbol.
     *
     * @param name valid symbol name
     * @return this builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder define(@NotNull final String name) {
        this.symbols = this.symbols.define(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Defines a string host symbol.
     *
     * @param name valid symbol name
     * @param value well-formed value
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name or value is malformed
     */
    @NotNull
    @Override
    public XiniLoader.Builder define(@NotNull final String name, @NotNull final String value) {
        this.symbols = this.symbols.define(Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(value, "value"));
        return this;
    }

    /**
     * Defines an integer host symbol.
     *
     * @param name valid symbol name
     * @param value integer value
     * @return this builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder define(@NotNull final String name, final long value) {
        this.symbols = this.symbols.define(Objects.requireNonNull(name, "name"), value);
        return this;
    }

    /**
     * Defines a boolean host symbol.
     *
     * @param name valid symbol name
     * @param value boolean value
     * @return this builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder define(@NotNull final String name, final boolean value) {
        this.symbols = this.symbols.define(Objects.requireNonNull(name, "name"), value);
        return this;
    }

    /**
     * Validates and defines an entire symbol map atomically.
     *
     * @param definitions symbol map
     * @return this builder
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key, string or value type is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder defines(@NotNull final Map<String, ?> definitions) {
        Objects.requireNonNull(definitions, "symbols");
        final XiniSymbols.Builder candidate = this.symbols.build().toBuilder();
        for (final Map.Entry<String, ?> entry : definitions.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "symbols key");
            final Object value = Objects.requireNonNull(entry.getValue(), "symbols value");
            apply(candidate, name, value);
        }
        this.symbols = candidate;
        return this;
    }

    /**
     * Adds names to the per-load environment allow-list after validating the complete call.
     *
     * @param names candidate names
     * @return this builder
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if a name is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder defineFromEnvironment(@NotNull final String... names) {
        final List<String> validated = validateNames(names);
        this.settings = this.settings.withEnvironmentNames(validated);
        return this;
    }

    /**
     * Marks names overridable after validating the complete call.
     *
     * @param names candidate names
     * @return this builder
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if a name is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder overridableSymbols(@NotNull final String... names) {
        final List<String> validated = validateNames(names);
        final XiniSymbols.Builder candidate = this.symbols.build().toBuilder();
        for (final String name : validated) {
            final XiniSymbols.Builder _ = candidate.overridable(name);
        }
        this.symbols = candidate;
        return this;
    }

    /**
     * Selects the fallback script ceiling.
     *
     * @param ceiling fallback ceiling
     * @return this builder
     * @throws NullPointerException if {@code ceiling} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder scripts(@NotNull final ScriptMode ceiling) {
        this.settings = this.settings.withScriptFallback(Objects.requireNonNull(ceiling, "ceiling"));
        return this;
    }

    /**
     * Replaces the script policy, whose ceiling becomes the fallback.
     *
     * @param policy policy of the host
     * @return this builder
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder scripts(@NotNull final ScriptPolicy policy) {
        this.settings = this.settings.withScriptPolicy(Objects.requireNonNull(policy, "policy"));
        return this;
    }

    /**
     * Replaces the executor factory of every load.
     *
     * @param factory executor factory of the host
     * @return this builder
     * @throws NullPointerException if {@code factory} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder executor(@NotNull final ScriptExecutorFactory factory) {
        this.settings = this.settings.withExecutorFactory(Objects.requireNonNull(factory, "factory"));
        return this;
    }

    /**
     * Adds or replaces one directory script grant.
     *
     * @param directory directory spelling
     * @param ceiling maximum mode below the directory
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path or grant count is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder scriptsBelow(@NotNull final Path directory, @NotNull final ScriptMode ceiling) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(ceiling, "ceiling");
        this.settings = this.settings.withDirectoryGrant(directory, ceiling);
        return this;
    }

    /**
     * Adds or replaces one module script grant.
     *
     * @param module module name
     * @param ceiling maximum mode for the files of the module
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name or grant count is invalid
     */
    @NotNull
    @Override
    public XiniLoader.Builder scriptsForModule(@NotNull final String module, @NotNull final ScriptMode ceiling) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(ceiling, "ceiling");
        this.settings = this.settings.withModuleGrant(module, ceiling);
        return this;
    }

    /**
     * Selects the persistent live-write target policy.
     *
     * @param policy host write policy
     * @return this builder
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder writePolicy(@NotNull final XiniWritePolicy policy) {
        this.settings = this.settings.withWritePolicy(Objects.requireNonNull(policy, "policy"));
        return this;
    }

    /**
     * Selects the options of saves that name none themselves.
     *
     * @param options save options
     * @return this builder
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder saveOptions(@NotNull final XiniSaveOptions options) {
        this.settings = this.settings.withSaveOptions(Objects.requireNonNull(options, "options"));
        return this;
    }

    /**
     * Selects the executor that delivers change notifications.
     *
     * @param executor executor for delivery tasks
     * @return this builder
     * @throws NullPointerException if {@code executor} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder listenerExecutor(@NotNull final Executor executor) {
        this.settings = this.settings.withListenerExecutor(Objects.requireNonNull(executor, "executor"));
        return this;
    }

    /**
     * Replaces the host resolvers, the host token and the live changes, and applies the settings of a state image when
     * the options carry them.
     *
     * @param options settings of the host
     * @return this builder
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalArgumentException if a setting of a state image is unknown or malformed
     */
    @NotNull
    @Override
    public XiniLoader.Builder host(@NotNull final XiniHostOptions options) {
        Objects.requireNonNull(options, "options");
        final Function<List<QuantityTypes>, Map<XiniPath, XiniValue>> values = options.liveValues();
        LoadSettings next = this.settings.withHost(options.resolvers(), Cancellations.guarded(options.cancelledWhen()),
                values == null ? null : new HostChanges(values, options.liveRemovals()));
        if (!options.settings().isEmpty()) {
            next = ImageSettings.apply(next, options.settings());
            this.symbols = next.hostSymbols().toBuilder();
        }
        this.settings = next;
        return this;
    }

    /**
     * Selects refused-override diagnostic leniency.
     *
     * @param lenient whether refused overrides are warnings
     * @return this builder
     */
    @NotNull
    @Override
    public XiniLoader.Builder lenientOverrides(final boolean lenient) {
        this.settings = this.settings.withLenientOverrides(lenient);
        return this;
    }

    /**
     * {@inheritDoc}
     *
     * @return this builder
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniLoader.Builder strictStrings() {
        this.settings = this.settings.withStrictStrings();
        return this;
    }

    /**
     * Registers a record, reached with the public lookup, for one quantity type.
     *
     * @param <T> record type
     * @param typeName name of the quantity type
     * @param recordType record class
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the pair is invalid or conflicts with a registration
     */
    @NotNull
    @Override
    public <T extends Record> XiniLoader.Builder quantity(@NotNull final String typeName,
                                                          @NotNull final Class<T> recordType) {
        return this.quantity(typeName, recordType, MethodHandles.publicLookup());
    }

    /**
     * Registers a record, reached with a given lookup, for one quantity type; the settings change only on success.
     *
     * @param <T> record type
     * @param typeName name of the quantity type
     * @param recordType record class
     * @param lookup lookup that reaches the constructor and the accessor
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the pair is invalid or conflicts with a registration
     */
    @NotNull
    @Override
    public <T extends Record> XiniLoader.Builder quantity(@NotNull final String typeName,
                                                          @NotNull final Class<T> recordType,
                                                          @NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(typeName, "typeName");
        Objects.requireNonNull(recordType, "recordType");
        Objects.requireNonNull(lookup, "lookup");
        this.settings = this.settings.withQuantityRecord(QuantityRecord.of(typeName, recordType, lookup));
        return this;
    }

    /**
     * Replaces the schema applied to subsequent builds.
     *
     * @param schema immutable schema
     * @return this builder
     * @throws NullPointerException if {@code schema} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder schema(@NotNull final XiniSchema schema) {
        this.schema = Objects.requireNonNull(schema, "schema");
        return this;
    }

    /**
     * Selects unknown-key handling for subsequent builds.
     *
     * @param handling unknown-key policy
     * @return this builder
     * @throws NullPointerException if {@code handling} is {@code null}
     */
    @NotNull
    @Override
    public XiniLoader.Builder unknownKeys(@NotNull final UnknownKeys handling) {
        this.unknownKeys = Objects.requireNonNull(handling, "handling");
        return this;
    }

    /**
     * Selects whether subsequent builds check the documentation of their files.
     *
     * @param check whether to check the documentation
     * @return this builder
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniLoader.Builder checkDocumentation(final boolean check) {
        this.documentation = this.documentation.withCheck(check);
        return this;
    }

    /**
     * Sets the level of one lint of the documentation check for subsequent builds.
     *
     * @param lint name or code of the lint
     * @param level level to report it at
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code lint} names no lint of the documentation check
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniLoader.Builder lint(@NotNull final String lint, @NotNull final XiniLintLevel level) {
        Objects.requireNonNull(level, "level");
        this.documentation = this.documentation.withLevel(lint, switch (level) {
            case ALLOW -> LintLevel.ALLOW;
            case WARN -> LintLevel.WARN;
            case DENY -> LintLevel.DENY;
            case FORBID -> LintLevel.FORBID;
        });
        return this;
    }

    /**
     * Copies current settings and symbols into a reusable loader, adopting the policy of the executor factory.
     *
     * @return a new immutable loader
     * @throws IllegalStateException if the factory's policy and a policy given to this builder grant different things
     */
    @NotNull
    @Override
    public XiniLoader build() {
        return new ConfiguredLoader(this.settings.withHostSymbols(this.symbols.build()).withAdoptedScriptPolicy(),
                this.schema, this.unknownKeys, this.documentation);
    }

    /**
     * Builds and loads one path.
     *
     * @param file path to load
     * @return a new configuration
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @throws XiniLoadException if loading fails
     */
    @NotNull
    @Blocking
    @Override
    public XiniConfig load(@NotNull final Path file) {
        return this.build().load(Objects.requireNonNull(file, "file"));
    }

    /**
     * Builds and loads one source.
     *
     * @param source source descriptor
     * @return a new configuration
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source is foreign
     * @throws XiniLoadException if loading fails
     */
    @NotNull
    @Blocking
    @Override
    public XiniConfig load(@NotNull final XiniSource source) {
        return this.build().load(Objects.requireNonNull(source, "source"));
    }

    /**
     * Builds and tries to load one path.
     *
     * @param file path to load
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniLoadResult tryLoad(@NotNull final Path file) {
        return this.build().tryLoad(Objects.requireNonNull(file, "file"));
    }

    /**
     * Builds and tries to load one source.
     *
     * @param source source descriptor
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source is foreign
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniLoadResult tryLoad(@NotNull final XiniSource source) {
        return this.build().tryLoad(Objects.requireNonNull(source, "source"));
    }

    /**
     * Builds and audits one path.
     *
     * @param file path to audit
     * @return the audit
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @ApiStatus.Experimental
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniAudit audit(@NotNull final Path file) {
        return this.build().audit(Objects.requireNonNull(file, "file"));
    }

    /**
     * Builds and audits one source.
     *
     * @param source source descriptor
     * @return the audit
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source is foreign
     */
    @ApiStatus.Experimental
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniAudit audit(@NotNull final XiniSource source) {
        return this.build().audit(Objects.requireNonNull(source, "source"));
    }

    /**
     * Applies one supported runtime value to a candidate symbol builder.
     *
     * @param target candidate builder
     * @param name validated by the symbol builder
     * @param value non-null map value
     * @throws IllegalArgumentException if the runtime type is unsupported
     */
    private static void apply(@NotNull final XiniSymbols.Builder target, @NotNull final String name,
                              @NotNull final Object value) {
        final XiniSymbols.Builder _ = switch (value) {
            case final String text -> target.define(name, text);
            case final Long integer -> target.define(name, integer.longValue());
            case final Integer integer -> target.define(name, integer.longValue());
            case final Short integer -> target.define(name, integer.longValue());
            case final Byte integer -> target.define(name, integer.longValue());
            case final Character character -> target.define(name, String.valueOf(character.charValue()));
            case final Boolean bool -> target.define(name, bool.booleanValue());
            default -> throw new IllegalArgumentException("unsupported symbol value type: "
                    + value.getClass().getName());
        };
    }

    /**
     * Validates a complete name array without changing builder state.
     *
     * @param names name array
     * @return immutable copy in caller order
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if a name is invalid
     */
    @NotNull
    private static List<String> validateNames(@NotNull final String... names) {
        Objects.requireNonNull(names, "names");
        final List<String> result = new ArrayList<>(names.length);
        final XiniSymbols.Builder validator = XiniSymbols.builder();
        for (int index = 0; index < names.length; index++) {
            final String name = Objects.requireNonNull(names[index], "names[" + index + ']');
            final XiniSymbols.Builder _ = validator.overridable(name);
            result.add(name);
        }
        return List.copyOf(result);
    }
}
