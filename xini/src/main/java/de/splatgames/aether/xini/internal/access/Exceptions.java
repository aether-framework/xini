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

package de.splatgames.aether.xini.internal.access;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the implementation access to the exceptions whose creation the public API does not show.
 *
 * <p>The package {@code exception} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniException} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Exceptions {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private Exceptions() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniException} is accepted, and only once. XiniException
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep XiniException from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(XiniException.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniException registers this access");
        }
        if (Exceptions.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        Exceptions.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     * @throws IllegalStateException if the public type has registered no implementation, which happens only while
     *         its own initialization is still running on this thread
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = Exceptions.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniException.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = Exceptions.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniException registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Creates one binding exception for package peers.
     *
     * @param failure complete safe failure
     * @param target requested record class, or {@code null}
     * @return new binding exception
     */
    @NotNull
    public static XiniBindException bind(@NotNull final Failure failure, @Nullable final Class<?> target) {
        return calls().bind(failure, target);
    }

    /**
     * Translates the framework's cancellation signal into the facade's exception.
     *
     * <p>The facade names no Aether Nodes type for cancellation, so every public operation that can be cancelled
     * passes the signal through here. The signal becomes the cause; the interrupt status is left as it is.
     *
     * @param cause the signal that ended the operation
     * @return the new exception, to be thrown by the caller
     * @throws NullPointerException if {@code cause} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static XiniCancelledException cancelled(@NotNull final CancelledException cause) {
        return calls().cancelled(AccessFailures.cancelled(), Objects.requireNonNull(cause, "cause"));
    }

    /**
     * Stores one refusal by checks.
     *
     * @param failure complete safe failure headed by {@code XINI4010}
     * @param path first changed absolute path of the refused change
     * @param failedChecks paths of the failed checks, in the order of the file
     * @return the new exception
     */
    @NotNull
    public static XiniCheckFailedException checkFailed(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final List<XiniPath> failedChecks) {
        return calls().checkFailed(failure, path, failedChecks);
    }

    /**
     * Returns the live rendering plan for package peers.
     *
     * @param source result, exception or files to ask
     * @return live plan, or {@code null} after deserialization
     */
    @Nullable
    public static RenderPlan plan(@NotNull final XiniException source) {
        return calls().plan(source);
    }

    /**
     * Stores the findings of one refused export.
     *
     * @param failure complete safe failure
     * @return the new exception
     */
    @NotNull
    public static XiniExportException export(@NotNull final Failure failure) {
        return calls().export(failure);
    }

    /**
     * Creates the exception.
     *
     * @param failure complete safe failure
     * @return the new exception
     */
    @NotNull
    public static XiniException internal(@NotNull final Failure failure) {
        return calls().internal(failure);
    }

    /**
     * Creates one load exception from a safe failure.
     *
     * @param failure complete load failure
     * @return a new load exception
     */
    @NotNull
    public static XiniLoadException load(@NotNull final Failure failure) {
        return calls().load(failure);
    }

    /**
     * Creates one missing-key exception.
     *
     * @param failure rendered access failure
     * @param path requested path
     * @param suggestion similar key or null
     * @return a new missing-key exception
     */
    @NotNull
    public static XiniMissingKeyException missingKey(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @Nullable final String suggestion) {
        return calls().missingKey(failure, path, suggestion);
    }

    /**
     * Stores one read-only refusal.
     *
     * @param failure complete safe failure headed by {@code XINI4000}
     * @param path requested absolute path
     * @return the new exception
     */
    @NotNull
    public static XiniReadOnlyException readOnly(@NotNull final Failure failure, @NotNull final XiniPath path) {
        return calls().readOnly(failure, path);
    }

    /**
     * Stores one refused save.
     *
     * @param failure complete safe failure
     * @param files outcome of every file with changes
     * @param file first conflicting file
     * @param loadedHash hash of the loaded bytes
     * @param currentHash hash of the bytes found, or {@code null} when the file is gone or could not be hashed
     * @return the new exception
     */
    @NotNull
    public static XiniSaveConflictException saveConflict(@NotNull final Failure failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files,
            @NotNull final XiniFile file,
            @NotNull final String loadedHash,
            @Nullable final String currentHash) {
        return calls().saveConflict(failure, files, file, loadedHash, currentHash);
    }

    /**
     * Stores one failed save.
     *
     * @param failure complete safe failure
     * @param files outcome of every file with changes
     * @return the new exception
     */
    @NotNull
    public static XiniSaveException save(@NotNull final Failure failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files) {
        return calls().save(failure, files);
    }

    /**
     * Creates one denied-script exception from the script mode of the defining file.
     *
     * @param failure rendered access failure
     * @param path requested path
     * @param mode script mode of the file that defines the script
     * @return a new denied-script exception
     */
    @NotNull
    public static XiniScriptDeniedException scriptDenied(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final EffectiveScriptMode mode) {
        return calls().scriptDenied(failure, path, mode);
    }

    /**
     * Creates the exception of a writing function that may not write.
     *
     * @param failure rendered failure with {@code XINI5009}
     * @param path path of the function
     * @param reason {@code Reason#IMMUTABLE_SNAPSHOT} or {@code Reason#WRITE_NOT_GRANTED}
     * @return a new denied-script exception; the file itself runs its scripts
     */
    @NotNull
    public static XiniScriptDeniedException writeNotAllowed(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final XiniScriptDeniedException.Reason reason) {
        return calls().writeNotAllowed(failure, path, reason);
    }

    /**
     * Creates the exception of a computed key whose scripts report an error, so no script failure exists.
     *
     * @param failure the safe failure data
     * @param path absolute path of the key
     * @return the exception, whose {@code failure} is {@code null}
     */
    @NotNull
    public static XiniScriptFailedException scriptBroken(@NotNull final Failure failure,
            @NotNull final XiniPath path) {
        return calls().scriptBroken(failure, path);
    }

    /**
     * Creates one script failure exception.
     *
     * @param failure rendered access failure whose first error is the trap
     * @param path requested path
     * @param scriptFailure structured failure of the script, redacted when the key is secret
     * @return a new exception
     */
    @NotNull
    public static XiniScriptFailedException scriptFailed(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final ScriptFailure scriptFailure) {
        return calls().scriptFailed(failure, path, scriptFailure);
    }

    /**
     * Creates one type exception from a rendered failure.
     *
     * @param failure rendered failure
     * @param path requested path
     * @param expected requested type name
     * @param found stored type name
     * @return a new type exception
     */
    @NotNull
    public static XiniTypeException type(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final String expected,
            @NotNull final String found) {
        return calls().type(failure, path, expected, found);
    }

    /**
     * Stores one failed live change.
     *
     * @param failure complete safe failure
     * @param path requested absolute path
     * @param reason refusal verdict, or {@code null} when no verdict describes the failure
     * @return the new exception
     */
    @NotNull
    public static XiniWriteException write(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @Nullable final XiniWritability reason) {
        return calls().write(failure, path, reason);
    }

    /**
     * Reports whether retained blocks of an exception use the human renderer's separator.
     *
     * @param source exception to ask
     * @return whether stored blocks use blank-line separators
     * @since 0.2.0
     */
    public static boolean humanBlocks(@NotNull final XiniException source) {
        return calls().humanBlocks(source);
    }

    /**
     * Creates a distinct exception with the same immutable failure state.
     *
     * @param source exception to copy
     * @return a new load exception
     * @since 0.2.0
     */
    @NotNull
    public static XiniLoadException copy(@NotNull final XiniLoadException source) {
        return calls().copy(source);
    }

    /**
     * Members that the public package keeps to itself.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Calls {

        /**
         * Creates one binding exception for package peers.
         *
         * @param failure complete safe failure
         * @param target requested record class, or {@code null}
         * @return new binding exception
         */
        @NotNull
        XiniBindException bind(@NotNull final Failure failure, @Nullable final Class<?> target);

        /**
         * Creates the exception of a cancelled operation.
         *
         * @param failure complete safe failure headed by {@code XINI5014}
         * @param cause the signal that ended the operation
         * @return the new exception
         * @since 0.2.0
         */
        @NotNull
        XiniCancelledException cancelled(@NotNull final Failure failure, @NotNull final Throwable cause);

        /**
         * Stores one refusal by checks.
         *
         * @param failure complete safe failure headed by {@code XINI4010}
         * @param path first changed absolute path of the refused change
         * @param failedChecks paths of the failed checks, in the order of the file
         * @return the new exception
         */
        @NotNull
        XiniCheckFailedException checkFailed(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @NotNull final List<XiniPath> failedChecks);

        /**
         * Returns the live rendering plan for package peers.
         *
         * @param source result, exception or files to ask
         * @return live plan, or {@code null} after deserialization
         */
        @Nullable
        RenderPlan plan(@NotNull final XiniException source);

        /**
         * Stores the findings of one refused export.
         *
         * @param failure complete safe failure
         * @return the new exception
         */
        @NotNull
        XiniExportException export(@NotNull final Failure failure);

        /**
         * Creates the exception.
         *
         * @param failure complete safe failure
         * @return the new exception
         */
        @NotNull
        XiniException internal(@NotNull final Failure failure);

        /**
         * Creates one load exception from a safe failure.
         *
         * @param failure complete load failure
         * @return a new load exception
         */
        @NotNull
        XiniLoadException load(@NotNull final Failure failure);

        /**
         * Creates one missing-key exception.
         *
         * @param failure rendered access failure
         * @param path requested path
         * @param suggestion similar key or null
         * @return a new missing-key exception
         */
        @NotNull
        XiniMissingKeyException missingKey(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @Nullable final String suggestion);

        /**
         * Stores one read-only refusal.
         *
         * @param failure complete safe failure headed by {@code XINI4000}
         * @param path requested absolute path
         * @return the new exception
         */
        @NotNull
        XiniReadOnlyException readOnly(@NotNull final Failure failure, @NotNull final XiniPath path);

        /**
         * Stores one refused save.
         *
         * @param failure complete safe failure
         * @param files outcome of every file with changes
         * @param file first conflicting file
         * @param loadedHash hash of the loaded bytes
         * @param currentHash hash of the bytes found, or {@code null} when the file is gone or could not be hashed
         * @return the new exception
         */
        @NotNull
        XiniSaveConflictException saveConflict(@NotNull final Failure failure,
                @NotNull final List<XiniSaveResult.FileOutcome> files,
                @NotNull final XiniFile file,
                @NotNull final String loadedHash,
                @Nullable final String currentHash);

        /**
         * Stores one failed save.
         *
         * @param failure complete safe failure
         * @param files outcome of every file with changes
         * @return the new exception
         */
        @NotNull
        XiniSaveException save(@NotNull final Failure failure,
                @NotNull final List<XiniSaveResult.FileOutcome> files);

        /**
         * Creates one denied-script exception from the script mode of the defining file.
         *
         * @param failure rendered access failure
         * @param path requested path
         * @param mode script mode of the file that defines the script
         * @return a new denied-script exception
         */
        @NotNull
        XiniScriptDeniedException scriptDenied(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @NotNull final EffectiveScriptMode mode);

        /**
         * Creates the exception of a writing function that may not write.
         *
         * @param failure rendered failure with {@code XINI5009}
         * @param path path of the function
         * @param reason {@code Reason#IMMUTABLE_SNAPSHOT} or {@code Reason#WRITE_NOT_GRANTED}
         * @return a new denied-script exception; the file itself runs its scripts
         */
        @NotNull
        XiniScriptDeniedException writeNotAllowed(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @NotNull final XiniScriptDeniedException.Reason reason);

        /**
         * Creates the exception of a computed key whose scripts report an error, so no script failure exists.
         *
         * @param failure the safe failure data
         * @param path absolute path of the key
         * @return the exception, whose {@code failure} is {@code null}
         */
        @NotNull
        XiniScriptFailedException scriptBroken(@NotNull final Failure failure, @NotNull final XiniPath path);

        /**
         * Creates one script failure exception.
         *
         * @param failure rendered access failure whose first error is the trap
         * @param path requested path
         * @param scriptFailure structured failure of the script, redacted when the key is secret
         * @return a new exception
         */
        @NotNull
        XiniScriptFailedException scriptFailed(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @NotNull final ScriptFailure scriptFailure);

        /**
         * Creates one type exception from a rendered failure.
         *
         * @param failure rendered failure
         * @param path requested path
         * @param expected requested type name
         * @param found stored type name
         * @return a new type exception
         */
        @NotNull
        XiniTypeException type(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @NotNull final String expected,
                @NotNull final String found);

        /**
         * Stores one failed live change.
         *
         * @param failure complete safe failure
         * @param path requested absolute path
         * @param reason refusal verdict, or {@code null} when no verdict describes the failure
         * @return the new exception
         */
        @NotNull
        XiniWriteException write(@NotNull final Failure failure,
                @NotNull final XiniPath path,
                @Nullable final XiniWritability reason);

        /**
         * Reports whether retained blocks of an exception use the human renderer's separator.
         *
         * @param source exception to ask
         * @return whether stored blocks use blank-line separators
         * @since 0.2.0
         */
        boolean humanBlocks(@NotNull final XiniException source);

        /**
         * Creates a distinct exception with the same immutable failure state.
         *
         * @param source exception to copy
         * @return a new load exception
         * @since 0.2.0
         */
        @NotNull
        XiniLoadException copy(@NotNull final XiniLoadException source);
    }
}
