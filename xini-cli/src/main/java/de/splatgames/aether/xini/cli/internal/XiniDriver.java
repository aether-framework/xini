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

import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.cli.Tracking;
import de.splatgames.aether.nodes.driver.cli.ValueParser;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.xini.Xini;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

/**
 * Creates the compiler drivers behind {@code xini check}, {@code xini explain} and {@code xini export}.
 *
 * <p>The check driver selects {@code .xini} and {@code .ini} files, checks each one on its own through the facade and
 * publishes nothing. Its build cache is disabled: the facade reads included files the driver cannot track, so a cached
 * result could replay stale diagnostics, and a disk cache would keep diagnostics of secret-bearing files. The output
 * target is in memory, so a check creates no directory. No environment variable adds options.
 *
 * <p>The command accepts an allow-list of the driver's options: those that select, report and classify diagnostics,
 * and {@code --root}. Every option that publishes output, names or inspects a cache, watches files or cleans a
 * directory is unknown to it, because such an option can print digests of a unit's text or other state derived from
 * secret values; the driver refuses it as an unknown option. The export driver accepts the same options and in
 * addition {@code --output}, {@code --format}, {@code --secrets}, {@code --omit-computed} and {@code --computed}; it
 * writes one output per unit below the output directory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniDriver {

    /**
     * Include root of the check: a unit below it may include other files below it.
     */
    @NotNull
    public static final OptionKey<Path> ROOT = OptionKey.value("--root", ValueParser.path())
            .metavar("dir")
            .help("let includes resolve below <dir> (default: the working directory)")
            .tracking(Tracking.AFFECTS_DIAGNOSTICS)
            .group("Build")
            .build();

    /**
     * Output format of an export; required.
     */
    @NotNull
    public static final OptionKey<ExportFormat> FORMAT = OptionKey.value("--format",
                    ValueParser.choice(ExportFormat.class))
            .metavar("format")
            .help("write each unit as JSON (json) or as one flattened XINI file (xini); a run removes the outputs"
                    + " earlier runs recorded in the same output directory")
            .required()
            .tracking(Tracking.AFFECTS_OUTPUT)
            .group("Export")
            .build();

    /**
     * Treatment of secret values in an export: masked or left out, never written.
     */
    @NotNull
    public static final OptionKey<ExportSecrets> SECRETS = OptionKey.value("--secrets",
                    ValueParser.choice(ExportSecrets.class))
            .metavar("policy")
            .help("write secret keys without their value (redact, the default: *** in JSON, the placeholder "
                    + "<redacted> in XINI, which does not load) or leave them out (omit)")
            .defaultValue(ExportSecrets.REDACT)
            .tracking(Tracking.AFFECTS_OUTPUT)
            .group("Export")
            .build();

    /**
     * Leaves computed keys out of an export instead of failing on them.
     */
    @NotNull
    public static final OptionKey<Boolean> OMIT_COMPUTED = OptionKey.flag("--omit-computed")
            .help("leave out keys whose value is a script instead of failing with XINI4100")
            .tracking(Tracking.AFFECTS_OUTPUT)
            .group("Export")
            .build();

    /**
     * Chooses what an export does with a computed key.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final OptionKey<ExportComputed> COMPUTED = OptionKey.value("--computed",
                    ValueParser.choice(ExportComputed.class))
            .metavar("policy")
            .help("evaluate computed keys (the default), write their script source (source, --format xini only) or "
                    + "leave them out (omit); the command line grants no script, so evaluate fails with XINI4100 and "
                    + "source with XINI4102")
            .defaultValue(ExportComputed.EVALUATE)
            .tracking(Tracking.AFFECTS_OUTPUT)
            .group("Export")
            .build();

    /**
     * Prevents construction of the static factory holder.
     *
     * @throws AssertionError always
     */
    private XiniDriver() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the options the command accepts.
     *
     * @return the allow-listed option set
     */
    @NotNull
    public static OptionSet options() {
        return common().build();
    }

    /**
     * Returns the options {@code export} accepts: those of {@code check}, the output directory and the export policy.
     *
     * @return the allow-listed option set of export
     */
    @NotNull
    public static OptionSet exportOptions() {
        return common()
                .add(StandardOptions.OUTPUT)
                .add(FORMAT)
                .add(SECRETS)
                .add(OMIT_COMPUTED)
                .add(COMPUTED)
                .conflicts(OMIT_COMPUTED, COMPUTED)
                .build();
    }

    /**
     * Starts the option set that check and export share.
     *
     * @return a builder holding the allow-listed diagnostic, selection and help options and {@code --root}
     */
    @NotNull
    private static OptionSet.Builder common() {
        return OptionSet.builder()
                .add(StandardOptions.DIAGNOSTIC_FORMAT)
                .add(StandardOptions.DIAGNOSTICS_OUTPUT)
                .add(StandardOptions.COLOR)
                .add(StandardOptions.ERROR_LIMIT)
                .add(StandardOptions.WARNING_LIMIT)
                .add(StandardOptions.WERROR)
                .add(StandardOptions.WARN)
                .add(StandardOptions.ALLOW)
                .add(StandardOptions.DENY)
                .add(StandardOptions.FORBID)
                .add(StandardOptions.JOBS)
                .add(StandardOptions.INCLUDE)
                .add(StandardOptions.EXCLUDE)
                .add(StandardOptions.PRINT_PLAN)
                .add(StandardOptions.TIMINGS)
                .add(StandardOptions.EXPLAIN)
                .add(StandardOptions.HELP)
                .add(StandardOptions.HELP_ADVANCED)
                .add(StandardOptions.VERSION)
                .add(ROOT);
    }

    /**
     * Creates a new check driver.
     *
     * <p>The call hashes the code source of the command line to form the compiler identity.
     *
     * @return a new immutable driver
     */
    @Blocking
    @NotNull
    public static CompilerDriver create() {
        final AtomicReference<Path> directory = new AtomicReference<>(Path.of("").toAbsolutePath());
        return CompilerDriver.builder(CompilerIdentity.of("xini", Xini.version(), XiniDriver.class))
                .options(options())
                .sources(InputScanner.extensions(".xini", ".ini"))
                .<Void>compiler(context -> CheckCompiler.compile(context, directory.get()), null)
                .output((parsed, working) -> {
                    directory.set(working);
                    return OutputTarget.memory();
                })
                .cache((parsed, working) -> BuildCache.disabled())
                .codes(CliCodes.registry())
                .envOptionsVariable(null)
                .build();
    }

    /**
     * Creates a new export driver.
     *
     * <p>The driver selects the same files as {@code check}, loads each one with scripts denied and writes one output
     * per unit below the {@code --output} directory, named after the unit with the extension of the format. Its build
     * cache is disabled for the reasons that hold for {@code check}.
     *
     * @return a new immutable driver
     */
    @Blocking
    @NotNull
    public static CompilerDriver createExport() {
        final AtomicReference<Path> directory = new AtomicReference<>(Path.of("").toAbsolutePath());
        return CompilerDriver.builder(CompilerIdentity.of("xini", Xini.version(), XiniDriver.class))
                .options(exportOptions())
                .sources(InputScanner.extensions(".xini", ".ini"))
                .<Void>compiler(context -> ExportCompiler.compile(context, directory.get()), null)
                .output((parsed, working) -> {
                    directory.set(working);
                    return OutputTarget.directory(working.resolve(parsed.get(StandardOptions.OUTPUT)));
                })
                .cache((parsed, working) -> BuildCache.disabled())
                .codes(CliCodes.registry())
                .envOptionsVariable(null)
                .build();
    }
}
