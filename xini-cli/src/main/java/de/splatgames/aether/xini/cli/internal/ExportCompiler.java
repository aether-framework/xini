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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Exports one driver unit: loads it as {@code check} does and, when it loads without errors, writes its values as
 * JSON or as one flattened XINI file.
 *
 * <p>The load denies scripts, as {@code check} does, so the export of a computed key fails with {@code XINI4100}
 * unless {@code --omit-computed} or {@code --computed omit} leaves such keys out, and {@code --computed source}
 * reports {@code XINI4102} for each. Secret values are always masked or left out; the text the
 * store writes is the only text of the file that reaches the output, and diagnostics come from the facade's already
 * masked projection. A unit whose load reports an error, or whose export fails, writes nothing and fails; the other
 * units of the run are exported all the same.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportCompiler {

    /**
     * Prevents construction of the stateless compiler callback holder.
     *
     * @throws AssertionError always
     */
    private ExportCompiler() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads the active unit, reports its diagnostics and writes its export.
     *
     * <p>The output is named after the unit's path below its source root with the extension of the format, so
     * {@code conf/a.ini} becomes {@code conf/a.json}. The facade's load and the store's export cannot be interrupted
     * midway; cancellation is observed before the load and while diagnostics are converted.
     *
     * @param context active job context
     * @param working absolute working directory of the run
     * @return a successful result without an interface; reported errors fail the unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the driver presents a unit without a file on the default file system
     */
    @NotNull
    static UnitResult<Void> compile(@NotNull final UnitContext<Void> context, @NotNull final Path working) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(working, "working");
        context.cancellation().checkCancelled();
        final Diagnostic refusal = ExportComputed.refusal(context.options());
        if (refusal != null) {
            context.diagnostics().emit(refusal);
            return UnitResult.none();
        }
        final XiniLoadResult result = CheckCompiler.load(context, working);
        CheckCompiler.emit(context, working, result.diagnostics());
        if (result.hasErrors()) {
            return UnitResult.none();
        }
        final ExportFormat format = context.options().get(XiniDriver.FORMAT);
        final XiniExport options = format.options()
                .withSecrets(context.options().get(XiniDriver.SECRETS).policy())
                .withComputed(ExportComputed.policy(context.options()));
        final String text;
        try {
            text = result.config().snapshot().export(options);
        } catch (final XiniException exception) {
            CheckCompiler.emit(context, working, exception.diagnostics());
            return UnitResult.none();
        }
        context.cancellation().checkCancelled();
        context.outputs().writeString(OutputPath.of(context.unitId()).withExtension(format.extension()), text);
        return UnitResult.none();
    }
}
