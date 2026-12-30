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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.live.LiveSaves;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.store.SavePlan;
import de.splatgames.aether.xini.store.XiniStore;
import de.splatgames.aether.xini.store.export.ExportResult;
import de.splatgames.aether.xini.store.export.ExportValues;
import de.splatgames.aether.xini.store.export.XiniExport;
import de.splatgames.aether.xini.store.export.XiniExporter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Implements one immutable snapshot view over a published state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SnapshotView extends ReadView implements XiniSnapshot {

    /**
     * Path that stands for every file of a plan that is never written.
     */
    @NotNull
    private static final Path PLANNED = Path.of("export.xini");

    /**
     * Immutable state represented by the view.
     */
    @NotNull
    private final PublishedState state;

    /**
     * Creates a snapshot over one loaded state.
     *
     * @param state published state
     * @throws NullPointerException if {@code state} is {@code null}
     */
    public SnapshotView(@NotNull final PublishedState state) {
        super(XiniPath.root());
        this.state = Objects.requireNonNull(state, "state");
    }

    /**
     * Returns this snapshot as its own root state source.
     *
     * @return this view
     */
    @NotNull
    @Override
    public ReadView root() {
        return this;
    }

    /**
     * Returns the represented state.
     *
     * @return the immutable state
     */
    @NotNull
    @Override
    public PublishedState state() {
        return this.state;
    }

    /**
     * Returns files with the root first.
     *
     * @return the immutable file list
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniFile> files() {
        return this.state.snapshot().files();
    }

    /**
     * Returns retained non-error diagnostics.
     *
     * @return immutable warnings and notes in report order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniDiagnostic> warnings() {
        return DiagnosticView.views(this.state.warnings());
    }

    /**
     * Renders retained non-error diagnostics with plain options.
     *
     * @return safe rendering, or an empty string without warnings
     */
    @NotNull
    @Override
    public String renderWarnings() {
        return this.state.plan().render(this.state.warnings(), false, XiniRender.plain().maxDiagnostics());
    }

    /**
     * Returns the represented revision.
     *
     * @return the positive revision
     */
    @Override
    public long revision() {
        return this.state.revision();
    }

    /**
     * Returns the quantity types of the loaded files.
     *
     * @return immutable types in load and declaration order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniType> quantityTypes() {
        return this.state.declaredQuantities().types();
    }

    /**
     * Finds the first quantity type of a name.
     *
     * @param name type name
     * @return first declared type, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Override
    public XiniType findQuantityType(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.state.declaredQuantities().find(name);
    }

    /**
     * Finds the quantity type of a name in the file of one module.
     *
     * @param module module name of the declaring file
     * @param name type name
     * @return declared type, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Override
    public XiniType findQuantityType(@NotNull final String module, @NotNull final String name) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        return this.state.declaredQuantities().find(module, name);
    }

    /**
     * Writes the values of the represented state in another format.
     *
     * @param options format and treatment of special keys
     * @return complete text
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws XiniExportException if a value cannot be written
     * @throws XiniScriptFailedException if the script of an evaluated computed key fails
     */
    @NotNull
    @Override
    public String export(@NotNull final XiniExport options) {
        Objects.requireNonNull(options, "options");
        final ExportResult result = XiniExporter.export(this.resolved(), new ExportValues() {
            /**
             * Returns the volatile value of a key.
             *
             * @param entry volatile entry of the files
             * @return value in memory, or null for the value of the file
             */
            @Nullable
            @Override
            public XiniValue current(@NotNull final ResolvedEntry entry) {
                final LiveLayer.Overlay overlay = SnapshotView.this.state.live().overlay(entry.path());
                return overlay == null ? null : overlay.value();
            }

            /**
             * Evaluates a computed key of a file whose scripts run, as a getter of this snapshot does.
             *
             * @param entry computed entry of the files
             * @return the result, or null for {@code None} or a key whose scripts do not run
             * @throws XiniScriptFailedException if the script of the key fails
             */
            @Nullable
            @Override
            public XiniValue evaluate(@NotNull final ResolvedEntry entry) {
                final PublishedState captured = SnapshotView.this.state;
                final EntryRead read = ReadView.evaluate(
                        captured, XiniPath.root(), captured.read(entry.path()), "export");
                return read.kind() == EntryRead.Kind.VALUE ? read.value() : null;
            }

            /**
             * Reports whether a file of the load writes {@code secret}.
             *
             * @return whether a script that was not analysed may read a secret
             */
            @Override
            public boolean writesSecret() {
                return SnapshotView.this.state.writesSecret();
            }

            /**
             * Names what the script of a computed key takes from files, which a flattened file has to carry.
             *
             * @param entry computed entry of the files
             * @return the references, empty for a key whose scripts do not run
             */
            @NotNull
            @Override
            public List<ScriptReference> scriptReferences(@NotNull final ResolvedEntry entry) {
                return SnapshotView.this.state.scripts().referencesOf(entry.path());
            }
        }, options, Cancellation.NONE);
        if (!result.isWritten()) {
            throw Exceptions.export(
                    Failure.of(DiagnosticList.of(result.diagnostics()), this.state.plan()));
        }
        return Objects.requireNonNull(result.text(), "text of a written export");
    }

    /**
     * Returns the resolved files with the unsaved changes applied to their text.
     *
     * <p>The plan of a save is the one place that knows what an unsaved change means in its file, so the export of a
     * state equals the export after a save and a reload. The planned files have no real path, because none is opened.
     *
     * @return resolved snapshot without volatile changes
     * @throws XiniExportException if an unsaved change cannot be written into its file
     */
    @NotNull
    private XiniResolvedSnapshot resolved() {
        if (this.state.live().pending().isEmpty()) {
            return this.state.snapshot();
        }
        final LoadKey load = this.state.snapshot().load();
        final SavePlan plan = XiniStore.builder().paths(resource -> PLANNED).build()
                .plan(this.state.evaluator(), load, this.state.live().pending(), Cancellation.NONE);
        if (plan.hasErrors()) {
            throw Exceptions.export(Failure.of(DiagnosticList.of(plan.diagnostics()), this.state.plan()));
        }
        return XiniStore.prospect(this.state.evaluator(), load, LiveSaves.images(plan.files()), Cancellation.NONE)
                .get(XiniModelQueries.SNAPSHOT, load);
    }

    /**
     * Returns root name, key count and revision without values.
     *
     * @return a bounded non-secret summary
     */
    @NotNull
    @Override
    public String toString() {
        final String root = Bounded.oneLine(Bounded.tail(this.files().getFirst().name()));
        return "XiniSnapshot[" + root + ", " + this.state.entriesBelow(XiniPath.root()).size()
                + " keys, revision "
                + this.state.revision() + ']';
    }
}
