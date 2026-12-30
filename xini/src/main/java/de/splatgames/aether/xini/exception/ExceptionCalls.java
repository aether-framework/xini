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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Answers the calls of {@link Exceptions} with the members its package keeps to itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExceptionCalls implements Exceptions.Calls {

    /**
     * Creates the stateless implementation.
     */
    ExceptionCalls() {
        // Nothing to prepare.
    }

    /**
     * Creates one binding exception for package peers.
     *
     * @param failure complete safe failure
     * @param target requested record class, or {@code null}
     * @return new binding exception
     */
    @NotNull
    @Override
    public XiniBindException bind(@NotNull final Failure failure, @Nullable final Class<?> target) {
        return XiniBindException.of(failure, target);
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
    @Override
    public XiniCheckFailedException checkFailed(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final List<XiniPath> failedChecks) {
        return new XiniCheckFailedException(failure, path, failedChecks);
    }

    /**
     * Returns the live rendering plan for package peers.
     *
     * @param source result, exception or files to ask
     * @return live plan, or {@code null} after deserialization
     */
    @Nullable
    @Override
    public RenderPlan plan(@NotNull final XiniException source) {
        return source.plan();
    }

    /**
     * Stores the findings of one refused export.
     *
     * @param failure complete safe failure
     * @return the new exception
     */
    @NotNull
    @Override
    public XiniExportException export(@NotNull final Failure failure) {
        return new XiniExportException(failure);
    }

    /**
     * Creates the exception of a cancelled operation.
     *
     * @param failure complete safe failure headed by {@code XINI5014}
     * @param cause the signal that ended the operation
     * @return the new exception
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniCancelledException cancelled(@NotNull final Failure failure, @NotNull final Throwable cause) {
        return new XiniCancelledException(failure, cause);
    }

    /**
     * Creates the exception.
     *
     * @param failure complete safe failure
     * @return the new exception
     */
    @NotNull
    @Override
    // the one place that creates the deprecated type; callers see it only as XiniException
    @SuppressWarnings("removal")
    public XiniException internal(@NotNull final Failure failure) {
        return new XiniInternalException(failure);
    }

    /**
     * Reports whether retained blocks of an exception use the human renderer's separator.
     *
     * @param source exception to ask
     * @return whether stored blocks use blank-line separators
     * @since 0.2.0
     */
    @Override
    public boolean humanBlocks(@NotNull final XiniException source) {
        return source.separatesHumanBlocks();
    }

    /**
     * Creates a distinct exception with the same immutable failure state.
     *
     * @param source exception to copy
     * @return a new load exception
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniLoadException copy(@NotNull final XiniLoadException source) {
        return source.duplicate();
    }

    /**
     * Creates one load exception from a safe failure.
     *
     * @param failure complete load failure
     * @return a new load exception
     */
    @NotNull
    @Override
    public XiniLoadException load(@NotNull final Failure failure) {
        return XiniLoadException.of(failure);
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
    @Override
    public XiniMissingKeyException missingKey(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @Nullable final String suggestion) {
        return XiniMissingKeyException.of(failure, path, suggestion);
    }

    /**
     * Stores one read-only refusal.
     *
     * @param failure complete safe failure headed by {@code XINI4000}
     * @param path requested absolute path
     * @return the new exception
     */
    @NotNull
    @Override
    public XiniReadOnlyException readOnly(@NotNull final Failure failure, @NotNull final XiniPath path) {
        return new XiniReadOnlyException(failure, path);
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
    @Override
    public XiniSaveConflictException saveConflict(@NotNull final Failure failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files,
            @NotNull final XiniFile file,
            @NotNull final String loadedHash,
            @Nullable final String currentHash) {
        return new XiniSaveConflictException(failure, files, file, loadedHash, currentHash);
    }

    /**
     * Stores one failed save.
     *
     * @param failure complete safe failure
     * @param files outcome of every file with changes
     * @return the new exception
     */
    @NotNull
    @Override
    public XiniSaveException save(@NotNull final Failure failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files) {
        return new XiniSaveException(failure, files);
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
    @Override
    public XiniScriptDeniedException scriptDenied(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final EffectiveScriptMode mode) {
        return XiniScriptDeniedException.of(failure, path, mode);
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
    @Override
    public XiniScriptDeniedException writeNotAllowed(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final XiniScriptDeniedException.Reason reason) {
        return XiniScriptDeniedException.writeNotAllowed(failure, path, reason);
    }

    /**
     * Creates the exception of a computed key whose scripts report an error, so no script failure exists.
     *
     * @param failure the safe failure data
     * @param path absolute path of the key
     * @return the exception, whose {@code failure} is {@code null}
     */
    @NotNull
    @Override
    public XiniScriptFailedException scriptBroken(@NotNull final Failure failure, @NotNull final XiniPath path) {
        return XiniScriptFailedException.broken(failure, path);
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
    @Override
    public XiniScriptFailedException scriptFailed(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final ScriptFailure scriptFailure) {
        return XiniScriptFailedException.of(failure, path, scriptFailure);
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
    @Override
    public XiniTypeException type(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @NotNull final String expected,
            @NotNull final String found) {
        return XiniTypeException.of(failure, path, expected, found);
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
    @Override
    public XiniWriteException write(@NotNull final Failure failure,
            @NotNull final XiniPath path,
            @Nullable final XiniWritability reason) {
        return new XiniWriteException(failure, path, reason);
    }
}
