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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Renders the {@code state} snapshot: what the calls of a case host do to a configuration loaded through the facade.
 *
 * <p>The case is loaded through {@link Xini#loader()} on in-memory files with {@code scripts(policy)}, the policy the
 * case host grants, write grants included; a host that grants nothing loads under its ceiling alone. Every entry is
 * read once before the first call, so a computed value that a call invalidates shows its new value. Each call of
 * the manifest member {@code calls} then runs through {@link XiniConfig#function(String)} and
 * {@link XiniFunction#tryCall(Object...)} and prints one line in the forms of the {@code results} snapshot:
 * {@code call f(args) = <type> <text>}, {@code = none}, {@code = Err <type> <text>}, {@code ! CODE [k1 > k2]} for a
 * trap, a limit, a refused write or a failed check, and {@code refused CODE...} for a call that never ran. Below it
 * follows, indented, every entry whose value changed through the call as {@code path = <type> <text>} or
 * {@code path ! CODE} for a read that fails, then {@code unsaved <paths>} when the unsaved changes of the
 * configuration changed. A secret value prints {@code ***}; a code is printed as it is. A load that fails prints one
 * line {@code load failed} with its codes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StateSnapshots {

    /**
     * Snapshot kind of the state after each host call.
     */
    static final String STATE = "state";

    /**
     * Prevents instances of the utility.
     */
    private StateSnapshots() {
    }

    /**
     * Renders the state snapshot of a directory case with its files, root, level, profile and host.
     *
     * <p>The case runs on the closure tier and, unless it is listed in {@link IsolatedTiers#EXCLUSIONS}, on the
     * isolated tier, and both have to give the same text.
     *
     * @param subject case and parsed manifest
     * @return snapshot text, one block per call
     * @throws AssertionError if the two tiers differ
     */
    @NotNull
    static String ofCase(@NotNull final ConformanceCase subject) {
        return ofCase(subject, !IsolatedTiers.EXCLUSIONS.containsKey(subject.name()));
    }

    /**
     * Renders the state snapshot of a directory case on the closure tier and, if asked, on the isolated tier too.
     *
     * @param subject case and parsed manifest
     * @param isolated whether the isolated tier runs and has to give the same text
     * @return snapshot text of the closure tier, one block per call
     * @throws AssertionError if the two tiers differ
     */
    @NotNull
    static String ofCase(@NotNull final ConformanceCase subject, final boolean isolated) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        final CaseHost host = subject.manifest().host();
        final String closure = state(files, subject.manifest().root(), subject.manifest().level(),
                subject.manifest().profile(), host, null);
        if (!isolated) {
            return closure;
        }
        try (IsolatedTiers.Lease lease = IsolatedTiers.lease(host)) {
            return IsolatedTiers.agree(STATE, closure, state(files, subject.manifest().root(),
                    subject.manifest().level(), subject.manifest().profile(), host, lease.factory()));
        }
    }

    /**
     * Loads files through the facade with the policy of a case host and renders the effect of each of its calls.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param level level of the root file
     * @param profile INI loader profile
     * @param host case host whose grants form the policy and whose calls run
     * @return snapshot text, one block per call
     * @throws IllegalArgumentException if the root is not one of the files
     */
    @NotNull
    static String state(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                        @NotNull final XiniLevel level, @NotNull final XiniProfile profile,
                        @NotNull final CaseHost host) {
        return state(files, root, level, profile, host, null);
    }

    /**
     * Loads files through the facade with the policy of a case host, running the scripts with an executor factory,
     * and renders the effect of each of its calls.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param level level of the root file
     * @param profile INI loader profile
     * @param host case host whose grants form the policy and whose calls run
     * @param factory executor factory whose policy the loader adopts, or {@code null} for the in-process default
     * @return snapshot text, one block per call
     * @throws IllegalArgumentException if the root is not one of the files
     */
    @NotNull
    private static String state(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                                @NotNull final XiniLevel level, @NotNull final XiniProfile profile,
                                @NotNull final CaseHost host, @Nullable final ScriptExecutorFactory factory) {
        final XiniLoader loader = loader(files, root, level, profile, host, factory);
        final XiniConfig config = loader.tryLoad(source(files, root)).configOrNull();
        if (config == null) {
            final XiniLoadResult result = loader.tryLoad(source(files, root));
            return "load failed " + String.join(" ", result.codes()) + "\n";
        }
        final StringBuilder text = new StringBuilder();
        Map<String, Shown> before = entries(config);
        List<XiniPath> unsaved = config.unsavedChanges();
        for (final HostCallSpec call : host.calls()) {
            text.append("call ").append(call.text()).append(' ').append(call(config, call)).append('\n');
            final Map<String, Shown> after = entries(config);
            for (final Map.Entry<String, Shown> entry : after.entrySet()) {
                if (!entry.getValue().equals(before.get(entry.getKey()))) {
                    text.append("  ").append(entry.getKey()).append(' ').append(entry.getValue().text())
                            .append('\n');
                }
            }
            final List<XiniPath> nowUnsaved = config.unsavedChanges();
            if (!nowUnsaved.equals(unsaved)) {
                text.append("  unsaved");
                for (final XiniPath path : nowUnsaved) {
                    text.append(' ').append(path);
                }
                text.append('\n');
            }
            before = after;
            unsaved = nowUnsaved;
        }
        return text.toString();
    }

    /**
     * Loads the files of a case through the facade.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param level level of the root file
     * @param profile INI loader profile
     * @param host case host
     * @return the live configuration, or {@code null} when the load fails
     * @throws IllegalArgumentException if the root is not one of the files
     */
    @Nullable
    static XiniConfig load(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                           @NotNull final XiniLevel level, @NotNull final XiniProfile profile,
                           @NotNull final CaseHost host) {
        return loader(files, root, level, profile, host, null).tryLoad(source(files, root)).configOrNull();
    }

    /**
     * Builds the loader of a case: in-memory files without the root, level, profile and the host's policy.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param level level of the root file
     * @param profile INI loader profile
     * @param host case host
     * @param factory executor factory whose policy the loader adopts, or {@code null} for the host's policy
     * @return the loader
     */
    @NotNull
    private static XiniLoader loader(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                                     @NotNull final XiniLevel level, @NotNull final XiniProfile profile,
                                     @NotNull final CaseHost host, @Nullable final ScriptExecutorFactory factory) {
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            if (!file.getKey().equals(root)) {
                memory.putBytes(file.getKey(), file.getValue());
            }
        }
        final XiniLoader.Builder silent = Xini.loader().files(memory).level(level).profile(profile);
        if (factory != null) {
            return silent.executor(factory).build();
        }
        final ScriptPolicy policy = host.policy();
        final ScriptMode ceiling = host.ceiling().fallback();
        if (policy != null) {
            return silent.scripts(policy).build();
        }
        return (ceiling == ScriptMode.DENY ? silent : silent.scripts(ceiling)).build();
    }

    /**
     * Returns the source of the root file.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @return the in-memory source
     * @throws IllegalArgumentException if the root is not one of the files
     */
    @NotNull
    private static XiniSource source(@NotNull final Map<String, byte[]> files, @NotNull final String root) {
        final byte[] bytes = files.get(Objects.requireNonNull(root, "root"));
        if (bytes == null) {
            throw new IllegalArgumentException("root '" + root + "' is not a file of the case");
        }
        return XiniSource.bytes(root, bytes);
    }

    /**
     * Runs one call and renders its outcome.
     *
     * @param config live configuration
     * @param call call of the case host
     * @return the outcome without the call text
     */
    @NotNull
    private static String call(@NotNull final XiniConfig config, @NotNull final HostCallSpec call) {
        final XiniCallResult result;
        try {
            final XiniFunction function = config.function(call.function().toString());
            result = function.tryCall(call.arguments().toArray());
        } catch (final XiniException exception) {
            return "refused " + exception.code();
        }
        final ScriptFailure failure = result.failure();
        if (failure != null) {
            final XiniValue error = result.errorOrNull();
            if (error != null) {
                return "= Err " + value(error);
            }
            final StringBuilder text = new StringBuilder("! ").append(failure.code().id()).append(" [");
            String separator = "";
            for (final XiniPath key : failure.keyChain()) {
                text.append(separator).append(key);
                separator = " > ";
            }
            return text.append(']').toString();
        }
        if (result.hasErrors()) {
            final StringBuilder text = new StringBuilder("refused");
            for (final XiniDiagnostic diagnostic : result.diagnostics()) {
                text.append(' ').append(diagnostic.code());
            }
            return text.toString();
        }
        final XiniValue delivered = result.valueOrNull();
        return delivered == null ? "= none" : "= " + value(delivered);
    }

    /**
     * Renders every entry of a configuration in its current state.
     *
     * <p>A secret value is compared by its revealed value, so a changed secret is listed, and shown as the mask.
     *
     * @param config live configuration
     * @return rendered value per canonical path, in entry order
     */
    @NotNull
    private static Map<String, Shown> entries(@NotNull final XiniConfig config) {
        final Map<String, Shown> rendered = new LinkedHashMap<>();
        final List<XiniEntry> entries = new ArrayList<>(config.entries());
        for (final XiniEntry entry : entries) {
            Shown shown;
            try {
                final XiniValue value = entry.value();
                final String text = "= " + value(value);
                shown = new Shown(text, value instanceof final XiniValue.Secret secret
                        ? text + ' ' + value(SecretPayloads.reveal(secret)) : text);
            } catch (final XiniException exception) {
                shown = new Shown("! " + exception.code(), "! " + exception.code());
            }
            rendered.put(entry.path().toString(), shown);
        }
        return rendered;
    }

    /**
     * Renders a value as its type and its escaped text, a secret as the mask.
     *
     * @param value value
     * @return {@code <type> <escaped text>} or {@code ***}
     */
    @NotNull
    private static String value(@NotNull final XiniValue value) {
        if (value instanceof XiniValue.Secret) {
            return XiniValue.MASK;
        }
        return value.type() + " " + ExecutionSnapshots.escape(value.text());
    }

    /**
     * One rendered entry: the text a snapshot shows and the text two states are compared by.
     *
     * @param text shown text, the mask for a secret
     * @param compared text that tells two states apart, the revealed value for a secret; never printed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shown(@NotNull String text, @NotNull String compared) {

        /**
         * Compares two rendered entries by the text that tells states apart.
         *
         * @param other other object
         * @return whether both entries render the same state
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Shown shown && this.compared.equals(shown.compared);
        }

        /**
         * Hashes the text that tells states apart.
         *
         * @return hash code
         */
        @Override
        public int hashCode() {
            return this.compared.hashCode();
        }

        /**
         * Renders the shown text only, never the compared one.
         *
         * @return the shown text
         */
        @NotNull
        @Override
        public String toString() {
            return this.text;
        }
    }
}
