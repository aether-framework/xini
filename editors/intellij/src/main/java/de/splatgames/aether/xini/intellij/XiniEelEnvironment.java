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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.platform.eel.EelApi;
import com.intellij.platform.eel.EelDescriptor;
import com.intellij.platform.eel.EelExecApi;
import com.intellij.platform.eel.EelOsFamily;
import com.intellij.platform.eel.path.EelPath;
import com.intellij.platform.eel.path.EelPathException;
import com.intellij.platform.eel.provider.EelNioBridgeServiceKt;
import com.intellij.platform.eel.provider.EelProviderUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/**
 * Implements the target-environment view through the IntelliJ Platform's environment API (Eel).
 *
 * <p>The platform describes the environment of a project that lives in a dev container, a WSL distribution or on an
 * SSH host with an {@link EelDescriptor}; {@link EelProviderUtil#toEelApiBlocking(EelDescriptor)} connects to it.
 * Environment variables come from the environment's default variable set and are read once per instance. Executables
 * are looked up on the environment's {@code PATH}. Paths of the environment are reached from the IDE through the
 * platform's NIO bridge, which lets standard {@link Files} operations read and write them; the bundled jar is copied
 * with {@link XiniServerCopy} below {@code .cache/xini-intellij/server} in the home directory of the environment's
 * user.
 *
 * <p>The suspending platform calls are bridged with {@link CoroutinesKt}{@code .runBlockingMaybeCancellable}, so
 * instances are meant for the background thread on which the platform creates the server command line. An instance
 * is used by one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniClientDescriptor
 */
final class XiniEelEnvironment implements XiniTargetEnvironment {

    /**
     * Options that request the environment's default variable set, the one processes started there receive.
     */
    @NotNull
    private static final EelExecApi.EnvironmentVariablesOptions DEFAULT_VARIABLES =
            new EelExecApi.EnvironmentVariablesOptions() {
            };

    /**
     * Descriptor of the environment, used to parse its paths.
     */
    @NotNull
    private final EelDescriptor descriptor;

    /**
     * Connection to the environment.
     */
    @NotNull
    private final EelApi eel;

    /**
     * Environment variables read on first use, or {@code null} before then.
     */
    @Nullable
    private Map<String, String> variables;

    /**
     * Connects to a non-local environment.
     *
     * @param descriptor descriptor of the project's environment
     * @throws NullPointerException if {@code descriptor} is {@code null}
     */
    XiniEelEnvironment(@NotNull final EelDescriptor descriptor) {
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.eel = EelProviderUtil.toEelApiBlocking(descriptor);
    }

    /**
     * Returns the descriptor's name.
     *
     * @return the platform's name of the environment
     */
    @Override
    @NotNull
    public String name() {
        return this.descriptor.getName();
    }

    /**
     * Tells whether the environment's operating-system family is Windows.
     *
     * @return {@code true} for a Windows environment
     */
    @Override
    public boolean windows() {
        return this.eel.getPlatform().getOsFamily() == EelOsFamily.Windows;
    }

    /**
     * Reads a variable from the environment's default variable set, fetching the set on first use.
     *
     * @param name variable name
     * @return the value, or {@code null} when the variable is not set
     * @throws IOException if the variable set cannot be fetched
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Override
    @Nullable
    public String variable(@NotNull final String name) throws IOException {
        Objects.requireNonNull(name, "name");
        Map<String, String> current = this.variables;
        if (current == null) {
            final EelExecApi.EnvironmentVariablesDeferred deferred =
                    this.eel.getExec().environmentVariables(DEFAULT_VARIABLES);
            current = call("read the environment variables of " + this.name(),
                    () -> CoroutinesKt.<Map<String, String>>runBlockingMaybeCancellable(
                            (scope, continuation) -> deferred.await(continuation)));
            this.variables = current;
        }
        return current.get(name);
    }

    /**
     * Tests the path through the NIO bridge.
     *
     * @param path absolute path in the environment's syntax
     * @return {@code true} when it names a regular file; {@code false} also when the environment cannot parse it
     * @throws IOException never; declared by the interface
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public boolean isRegularFile(@NotNull final String path) throws IOException {
        Objects.requireNonNull(path, "path");
        final Path bridged;
        try {
            bridged = EelNioBridgeServiceKt.asNioPath(EelPath.parse(path, this.descriptor));
        } catch (final EelPathException ignored) {
            return false;
        }
        return Files.isRegularFile(bridged);
    }

    /**
     * Returns the first match of the environment's {@code PATH} lookup.
     *
     * @param executable executable file name
     * @return the match in the environment's syntax, or {@code null} when there is none
     * @throws IOException if the lookup fails
     * @throws NullPointerException if {@code executable} is {@code null}
     */
    @Override
    @Nullable
    public String findExecutable(@NotNull final String executable) throws IOException {
        Objects.requireNonNull(executable, "executable");
        final EelExecApi exec = this.eel.getExec();
        final List<? extends EelPath> found = call("look up " + executable + " in " + this.name(),
                () -> CoroutinesKt.<List<? extends EelPath>>runBlockingMaybeCancellable(
                        (scope, continuation) -> exec.findExeFilesInPath(executable, continuation)));
        return found.isEmpty() ? null : found.getFirst().toString();
    }

    /**
     * Reads the {@code release} file of the Java home of an executable through the environment's file system.
     *
     * @param java absolute path of the executable in the environment's syntax
     * @return the text, or {@code null} when the path cannot be parsed or there is no readable file
     * @throws NullPointerException if {@code java} is {@code null}
     * @since 0.2.0
     */
    @Override
    @Nullable
    public String javaRelease(@NotNull final String java) {
        Objects.requireNonNull(java, "java");
        try {
            return XiniServerLocation.localRelease(
                    EelNioBridgeServiceKt.asNioPath(EelPath.parse(java, this.descriptor)));
        } catch (final EelPathException ignored) {
            return null;
        }
    }

    /**
     * Copies the jar below {@code .cache/xini-intellij/server} in the home directory of the environment's user.
     *
     * @param localJar existing jar on the IDE's machine
     * @return the copy's path in the environment's syntax
     * @throws IOException if the copy cannot be created
     * @throws NullPointerException if {@code localJar} is {@code null}
     */
    @Override
    @NotNull
    public String installServerJar(@NotNull final Path localJar) throws IOException {
        Objects.requireNonNull(localJar, "localJar");
        final EelPath root;
        try {
            root = this.eel.getUserInfo().getHome().resolve(".cache").resolve("xini-intellij").resolve("server");
        } catch (final EelPathException exception) {
            throw new IOException("The home directory of " + this.name() + " cannot hold the language server.",
                    exception);
        }
        final Path bridgedRoot = EelNioBridgeServiceKt.asNioPath(root);
        final Path copy = XiniServerCopy.install(localJar, bridgedRoot);
        try {
            // The copy's environment path is rebuilt from the environment's own root, name by name: converting the
            // bridged path back changed its signature between platform versions.
            EelPath target = root;
            for (final Path name : bridgedRoot.relativize(copy)) {
                target = target.resolve(name.toString());
            }
            return target.toString();
        } catch (final EelPathException exception) {
            throw new IOException("The copied language server " + copy + " has no path inside " + this.name() + ".",
                    exception);
        }
    }

    /**
     * Runs a platform call and turns its failures into an {@link IOException}, keeping cancellation intact.
     *
     * @param action description of the call for the failure message
     * @param call call to run
     * @param <T> result type
     * @return the call's result
     * @throws IOException if the call fails other than by cancellation
     * @throws NullPointerException if {@code action} or {@code call} is {@code null}, or the call returns {@code null}
     */
    @NotNull
    private static <T> T call(@NotNull final String action, @NotNull final Supplier<T> call) throws IOException {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(call, "call");
        try {
            return Objects.requireNonNull(call.get(), action);
        } catch (final Exception exception) {
            // Kotlin code may throw checked exceptions that no Java signature declares, so every exception is caught.
            if (exception instanceof final CancellationException cancellation) {
                throw cancellation;
            }
            if (exception instanceof final RuntimeException unchecked && exception instanceof ControlFlowException) {
                throw unchecked;
            }
            throw new IOException("Could not " + action + ": " + exception.getMessage(), exception);
        }
    }
}
