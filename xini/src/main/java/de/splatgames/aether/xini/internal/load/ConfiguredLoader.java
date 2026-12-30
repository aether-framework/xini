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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.bridge.Cancellations;
import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.audit.AuditSession;
import de.splatgames.aether.xini.internal.audit.DocumentationRun;
import de.splatgames.aether.xini.internal.bind.SchemaCheck;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.session.LoadValidator;
import de.splatgames.aether.xini.internal.view.AuditView;
import de.splatgames.aether.xini.internal.view.SnapshotView;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements an immutable, reusable loader and owns the conversion from outcomes to facade exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConfiguredLoader implements XiniLoader {

    /**
     * Immutable settings copied from a builder.
     */
    @NotNull
    private final LoadSettings settings;

    /**
     * Optional schema validated before a configuration is published.
     */
    @Nullable
    private final XiniSchema schema;

    /**
     * Unknown-key handling used when a schema is present.
     */
    @NotNull
    private final UnknownKeys unknownKeys;

    /**
     * Store of disk files for the saves of every configuration.
     */
    @NotNull
    private final XiniFileStore fileStore;

    /**
     * Whether and how loads check the documentation of their files.
     *
     * @since 0.2.0
     */
    @NotNull
    private final DocumentationRun documentation;

    /**
     * Creates one configured loader.
     *
     * @param settings immutable settings
     * @param schema optional schema, or {@code null}
     * @param unknownKeys unknown-key handling retained with the schema
     * @throws NullPointerException if {@code settings} or {@code unknownKeys} is {@code null}
     */
    public ConfiguredLoader(@NotNull final LoadSettings settings, @Nullable final XiniSchema schema,
                     @NotNull final UnknownKeys unknownKeys) {
        this(settings, schema, unknownKeys, DocumentationRun.OFF);
    }

    /**
     * Creates one configured loader that may check documentation.
     *
     * @param settings immutable settings
     * @param schema optional schema, or {@code null}
     * @param unknownKeys unknown-key handling retained with the schema
     * @param documentation whether and how loads check the documentation of their files
     * @throws NullPointerException if {@code settings} or {@code unknownKeys} is {@code null}
     * @since 0.2.0
     */
    public ConfiguredLoader(@NotNull final LoadSettings settings, @Nullable final XiniSchema schema,
                            @NotNull final UnknownKeys unknownKeys, @NotNull final DocumentationRun documentation) {
        this(settings, schema, unknownKeys, XiniFileStore.disk(), documentation);
    }

    /**
     * Creates one configured loader saving through another disk store.
     *
     * @param settings immutable settings
     * @param schema optional schema, or {@code null}
     * @param unknownKeys unknown-key handling retained with the schema
     * @param fileStore store of disk files
     * @param documentation whether and how loads check the documentation of their files
     * @throws NullPointerException if an argument other than {@code schema} is {@code null}
     */
    private ConfiguredLoader(@NotNull final LoadSettings settings, @Nullable final XiniSchema schema,
                             @NotNull final UnknownKeys unknownKeys, @NotNull final XiniFileStore fileStore,
                             @NotNull final DocumentationRun documentation) {
        this.documentation = Objects.requireNonNull(documentation, "documentation");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.schema = schema;
        this.unknownKeys = Objects.requireNonNull(unknownKeys, "unknownKeys");
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
    }

    /**
     * Returns a loader whose configurations save through another disk store.
     *
     * <p>Loading is not affected, and {@link #toBuilder()} does not carry the store over.
     *
     * @param store store of disk files
     * @return a new loader with the same settings
     * @throws NullPointerException if {@code store} is {@code null}
     */
    @NotNull
    public ConfiguredLoader withFileStore(@NotNull final XiniFileStore store) {
        return new ConfiguredLoader(this.settings, this.schema, this.unknownKeys, store, this.documentation);
    }

    /**
     * Returns the store of disk files.
     *
     * @return store used by saves
     */
    @NotNull
    public XiniFileStore fileStore() {
        return this.fileStore;
    }

    /**
     * Returns the immutable load settings.
     *
     * @return settings of every load
     */
    @NotNull
    public LoadSettings settings() {
        return this.settings;
    }

    /**
     * Returns the check that follows the language checks of a load.
     *
     * <p>Registered quantity records are checked first, against every quantity type the files declare; when one cannot
     * hold its type's base type, the schema is not checked, since it could read the record.
     *
     * <p>When the loader checks documentation, the documentation check runs after them and its findings follow
     * theirs.
     *
     * @return quantity, schema and documentation check, or null without registrations, schema and documentation
     */
    @Nullable
    public LoadValidator validator() {
        final LoadValidator values = this.valueValidator();
        if (!this.documentation.enabled()) {
            return values;
        }
        return (state, cancellation) -> {
            final List<Diagnostic> found = new ArrayList<>();
            if (values != null) {
                found.addAll(values.validate(state, cancellation));
            }
            found.addAll(this.documentation.check(state.evaluator(), state.snapshot().load(), cancellation));
            return found;
        };
    }

    /**
     * Returns the check of registered quantity records and of the schema.
     *
     * @return quantity and schema check, or null without registrations and schema
     * @since 0.2.0
     */
    @Nullable
    private LoadValidator valueValidator() {
        final QuantityRecords records = this.settings.quantityRecords();
        if (this.schema == null && records.isEmpty()) {
            return null;
        }
        return (state, cancellation) -> {
            final List<Diagnostic> narrow = records.check(state, cancellation);
            if (!narrow.isEmpty() || this.schema == null) {
                return narrow;
            }
            return SchemaCheck.diagnostics(new SnapshotView(state), this.schema, this.unknownKeys, cancellation);
        };
    }

    /**
     * Loads one default-file-system path.
     *
     * @param file path to load
     * @return a new configuration
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @throws XiniCancelledException if the token of the host options cancels the operation
     * @throws XiniLoadException if loading fails
     */
    @NotNull
    @Blocking
    @Override
    public XiniConfig load(@NotNull final Path file) {
        return this.tryLoad(Objects.requireNonNull(file, "file")).configOrThrow();
    }

    /**
     * Loads one path without converting reported errors to an exception.
     *
     * @param file path to load
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     * @throws XiniCancelledException if the token of the host options cancels the operation
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniLoadResult tryLoad(@NotNull final Path file) {
        return this.tryLoad(XiniSource.file(Objects.requireNonNull(file, "file")));
    }

    /**
     * Loads one facade-created source.
     *
     * @param source source descriptor
     * @return a new configuration
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source was not created by the facade
     * @throws XiniCancelledException if the token of the host options cancels the operation
     * @throws XiniLoadException if loading fails
     */
    @NotNull
    @Blocking
    @Override
    public XiniConfig load(@NotNull final XiniSource source) {
        return this.tryLoad(Objects.requireNonNull(source, "source")).configOrThrow();
    }

    /**
     * Loads one facade-created source without converting reported errors to an exception.
     *
     * @param source source descriptor
     * @return loaded configuration or diagnostic failure
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source was not created by the facade
     * @throws XiniCancelledException if the token of the host options cancels the operation
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniLoadResult tryLoad(@NotNull final XiniSource source) {
        Objects.requireNonNull(source, "source");
        final SourceSpec spec = SourceSpec.of(source);
        final LoadOutcome outcome;
        try {
            outcome = LoadSession.load(this.settings, spec.root(), this.validator());
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
        if (!outcome.isLoaded()) {
            return LoadResults.failed(outcome.failure());
        }
        final LiveConfig config = new LiveConfig(outcome.state(), this, spec);
        return LoadResults.loaded(config, outcome.state());
    }

    /**
     * Audits one path.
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
        return this.audit(XiniSource.file(Objects.requireNonNull(file, "file")));
    }

    /**
     * Audits one facade-created source with these settings; the schema takes no part.
     *
     * @param source source descriptor
     * @return the audit
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source was not created by the facade
     */
    @ApiStatus.Experimental
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniAudit audit(@NotNull final XiniSource source) {
        Objects.requireNonNull(source, "source");
        final SourceSpec spec = SourceSpec.of(source);
        try {
            return new AuditView(AuditSession.audit(this.settings, spec.root(), this.documentation));
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
    }

    /**
     * Returns an independent builder carrying these settings.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Override
    public Builder toBuilder() {
        return new LoaderBuilder(this.settings, this.schema, this.unknownKeys, this.documentation);
    }

    /**
     * Returns content-free loader settings.
     *
     * @return a stable loader summary
     */
    @NotNull
    @Override
    public String toString() {
        final String validation = this.schema == null ? "" : ", schema=" + this.schema.keys().size()
                + " keys, unknownKeys=" + this.unknownKeys;
        return "XiniLoader[" + this.settings + validation + this.documentation + ']';
    }
}
