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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.diagnostic.XiniSaveCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.store.internal.Bounded;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.Charset;
import java.util.List;
import java.util.Objects;

/**
 * Builds the value-free diagnostics emitted while planning and executing saves.
 *
 * <p>Every file-level report points at offset zero of the loaded source revision. Arguments are bounded resource and
 * model-path displays, hashes, counts or fixed operational reasons; configuration values never enter a report.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SaveReports {

    /**
     * Prevents construction of the stateless namespace.
     */
    private SaveReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a source that cannot produce safe writable bytes.
     *
     * <p>The message names the first changed key of the file and the reason in prose, and a note names the file. A
     * file without a changed key - its whole text was replaced - is named in the message itself, and needs no note.
     *
     * @param sourceId loaded source revision
     * @param resource resource identity
     * @param paths changed model paths of the file, in change order; empty when no single key changed
     * @param reason fixed refusal reason, in prose
     * @return file-level diagnostic
     * @throws NullPointerException if {@code paths} or {@code reason} is {@code null}
     */
    @NotNull
    static Diagnostic notWritable(@NotNull final SourceId sourceId, @NotNull final ResourceId resource,
                                  @NotNull final List<XiniPath> paths, @NotNull final String reason) {
        final boolean keyed = !paths.isEmpty();
        final Arg[] arguments = {
                Arg.code("target", keyed ? Bounded.path(paths.getFirst().toString())
                        : EditPlanner.fileDisplay(resource)),
                Arg.text("reason", Objects.requireNonNull(reason, "reason"))
        };
        final Diagnostic.Builder builder = Diagnostic.builder(XiniWriteCodes.NOT_WRITABLE,
                        XiniWriteCodes.NOT_WRITABLE.message(arguments))
                .primary(Span.of(sourceId, 0, 0), "this file");
        return (keyed ? builder.note(EditPlanner.writtenTo(resource)) : builder).build();
    }

    /**
     * Reports an edit replacement outside the file charset.
     *
     * @param sourceId loaded source revision
     * @param path changed model path
     * @param charset selected file charset
     * @return file-level diagnostic
     */
    @NotNull
    static Diagnostic unencodable(@NotNull final SourceId sourceId, @NotNull final XiniPath path,
                                  @NotNull final Charset charset) {
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("charset", charset.name())
        };
        return fileDiagnostic(XiniWriteCodes.UNENCODABLE, arguments, sourceId);
    }

    /**
     * Reports a mismatch between edited text and its parsed tree.
     *
     * @param sourceId loaded source revision
     * @param resource resource identity
     * @return file-level bug diagnostic
     */
    @NotNull
    static Diagnostic reparseMismatch(@NotNull final SourceId sourceId, @NotNull final ResourceId resource) {
        return fileDiagnostic(XiniSaveCodes.REPARSE_MISMATCH,
                new Arg[]{Arg.code("file", EditPlanner.fileDisplay(resource))}, sourceId);
    }

    /**
     * Reports disagreement between intended and freshly resolved model state.
     *
     * @param sourceId loaded source revision
     * @param resource resource expected to carry the path
     * @param path first disagreeing model path
     * @return file-level bug diagnostic
     */
    @NotNull
    static Diagnostic valueMismatch(@NotNull final SourceId sourceId, @NotNull final ResourceId resource,
                                    @NotNull final XiniPath path) {
        final Arg[] arguments = {
                Arg.code("file", EditPlanner.fileDisplay(resource)),
                Arg.code("path", Bounded.path(path.toString()))
        };
        return fileDiagnostic(XiniSaveCodes.VALUE_MISMATCH, arguments, sourceId);
    }

    /**
     * Reports that the changed files would exceed a limit of the load.
     *
     * <p>The finding of the model is kept with its code and its message, which names the limit. Its position is not: it
     * lies in the planned text, which nobody has seen.
     *
     * @param sourceId loaded source revision
     * @param finding limit finding of the planned files
     * @return file-level diagnostic
     */
    @NotNull
    static Diagnostic limitExceeded(@NotNull final SourceId sourceId, @NotNull final Diagnostic finding) {
        return Diagnostic.builder(Objects.requireNonNull(finding.code(), "code of a limit finding"), finding.message())
                .primary(Span.of(sourceId, 0, 0), "with the changes in this file")
                .build();
    }

    /**
     * Reports current bytes that differ from the loaded fingerprint.
     *
     * @param file planned file
     * @param currentHash current lower-case digest, or {@code null} when the probe bound prevented hashing
     * @return file-level conflict diagnostic
     */
    @NotNull
    static Diagnostic fileChanged(@NotNull final SavePlan.FilePlan file, @Nullable final String currentHash) {
        final Arg[] arguments = {Arg.code("file", EditPlanner.fileDisplay(file.resource()))};
        final String observed = currentHash == null ? "unavailable" : currentHash;
        return fileBuilder(XiniSaveCodes.FILE_CHANGED_ON_DISK, arguments, file.sourceId())
                .note("loaded " + file.expected().sha256() + ", on disk " + observed)
                .build();
    }

    /**
     * Reports that a loaded file disappeared.
     *
     * @param file planned file
     * @return file-level conflict diagnostic
     */
    @NotNull
    static Diagnostic fileDeleted(@NotNull final SavePlan.FilePlan file) {
        return fileDiagnostic(XiniSaveCodes.FILE_DELETED,
                new Arg[]{Arg.code("file", EditPlanner.fileDisplay(file.resource()))}, file.sourceId());
    }

    /**
     * Reports refusal after all atomic-replacement attempts.
     *
     * @param file planned file
     * @param attempts total replacement attempts
     * @param reason bounded writer reason
     * @return file-level write diagnostic
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    static Diagnostic replaceRefused(@NotNull final SavePlan.FilePlan file, final int attempts,
                                     @NotNull final String reason) {
        final Arg[] arguments = {
                Arg.code("file", EditPlanner.fileDisplay(file.resource())),
                Arg.number("attempts", attempts),
                Arg.text("reason", Objects.requireNonNull(reason, "reason"))
        };
        return fileDiagnostic(XiniSaveCodes.REPLACE_REFUSED, arguments, file.sourceId());
    }

    /**
     * Reports an unsupported atomic replacement.
     *
     * @param file planned file
     * @return file-level write diagnostic with opt-in fallback help
     */
    @NotNull
    static Diagnostic notAtomic(@NotNull final SavePlan.FilePlan file) {
        final Arg[] arguments = {Arg.code("file", EditPlanner.fileDisplay(file.resource()))};
        return fileBuilder(XiniSaveCodes.NOT_ATOMIC, arguments, file.sourceId())
                .help("call `withInPlaceFallback(true)` only when a non-atomic rewrite is acceptable")
                .build();
    }

    /**
     * Reports another path, probe or writer failure.
     *
     * @param file planned file
     * @param reason fixed or bounded store reason
     * @return file-level I/O diagnostic
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    static Diagnostic writeFailed(@NotNull final SavePlan.FilePlan file, @NotNull final String reason) {
        final Arg[] arguments = {
                Arg.code("file", EditPlanner.fileDisplay(file.resource())),
                Arg.text("reason", Objects.requireNonNull(reason, "reason"))
        };
        return fileDiagnostic(XiniSaveCodes.WRITE_FAILED, arguments, file.sourceId());
    }

    /**
     * Reports a rewrite in place that failed after it may have changed the file.
     *
     * @param file planned file
     * @param reason fixed or bounded store reason
     * @return file-level I/O diagnostic whose note names the possible damage
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    static Diagnostic writeTorn(@NotNull final SavePlan.FilePlan file, @NotNull final String reason) {
        final Arg[] arguments = {
                Arg.code("file", EditPlanner.fileDisplay(file.resource())),
                Arg.text("reason", Objects.requireNonNull(reason, "reason"))
        };
        return fileBuilder(XiniSaveCodes.WRITE_FAILED, arguments, file.sourceId())
                .note("the file may hold only part of the new text")
                .build();
    }

    /**
     * Notes a successful explicitly allowed in-place rewrite.
     *
     * @param file planned file
     * @return file-level information diagnostic
     */
    @NotNull
    static Diagnostic writtenInPlace(@NotNull final SavePlan.FilePlan file) {
        return fileDiagnostic(XiniSaveCodes.WRITTEN_IN_PLACE,
                new Arg[]{Arg.code("file", EditPlanner.fileDisplay(file.resource()))}, file.sourceId());
    }

    /**
     * Notes that an external change was deliberately overwritten.
     *
     * @param file planned file
     * @return file-level information diagnostic
     */
    @NotNull
    static Diagnostic overwritten(@NotNull final SavePlan.FilePlan file) {
        return fileDiagnostic(XiniSaveCodes.EXTERNAL_CHANGE_OVERWRITTEN,
                new Arg[]{Arg.code("file", EditPlanner.fileDisplay(file.resource()))}, file.sourceId());
    }

    /**
     * Reports that execution stopped after replacing only part of the changed files.
     *
     * @param written number of files already replaced
     * @param total number of changed files in the plan
     * @return incomplete-save diagnostic
     */
    @NotNull
    static Diagnostic incomplete(final int written, final int total) {
        final Arg[] arguments = {Arg.number("written", written), Arg.number("total", total)};
        return Diagnostic.builder(XiniSaveCodes.SAVE_INCOMPLETE,
                XiniSaveCodes.SAVE_INCOMPLETE.message(arguments)).build();
    }

    /**
     * Builds one file-level diagnostic for a write code.
     *
     * @param code diagnostic declaration
     * @param arguments bounded value-free arguments
     * @param sourceId loaded source revision
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic fileDiagnostic(@NotNull final XiniWriteCodes code, @NotNull final Arg[] arguments,
                                             @NotNull final SourceId sourceId) {
        return Diagnostic.builder(code, code.message(arguments))
                .primary(Span.of(sourceId, 0, 0), "this file")
                .build();
    }

    /**
     * Builds one file-level diagnostic for a save code.
     *
     * @param code diagnostic declaration
     * @param arguments bounded value-free arguments
     * @param sourceId loaded source revision
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic fileDiagnostic(@NotNull final XiniSaveCodes code, @NotNull final Arg[] arguments,
                                             @NotNull final SourceId sourceId) {
        return fileBuilder(code, arguments, sourceId).build();
    }

    /**
     * Starts one file-level save diagnostic for optional notes or help.
     *
     * @param code diagnostic declaration
     * @param arguments bounded value-free arguments
     * @param sourceId loaded source revision
     * @return diagnostic builder with a zero-width primary site
     */
    @NotNull
    private static Diagnostic.Builder fileBuilder(@NotNull final XiniSaveCodes code,
                                                   @NotNull final Arg[] arguments,
                                                   @NotNull final SourceId sourceId) {
        return Diagnostic.builder(code, code.message(arguments))
                .primary(Span.of(sourceId, 0, 0), "this file");
    }
}
