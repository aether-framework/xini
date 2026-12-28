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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.edit.XiniTransaction;
import de.splatgames.aether.xini.event.XiniChangeListener;
import de.splatgames.aether.xini.event.XiniSubscription;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NonBlocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Provides thread-safe reads and serialized live writes for one loaded configuration.
 *
 * <p>A configuration owns no thread, file handle, or closeable resource. Every individual read answers from one current
 * immutable state. Section views obtained from this configuration are live and consult that same current state on every
 * operation. A retained {@link XiniSnapshot} and all section views obtained from it keep one immutable revision.
 * Persistent writes are planned immediately but remain unsaved until {@link #save()}; volatile writes affect only live
 * reads.
 *
 * <h2>Atomic edits</h2>
 * One edit callback can read its candidate state through the supplied transaction and publish several net changes as
 * one
 * revision. Nested edits and direct writes from the callback thread join the same transaction. A callback exception or
 * rollback publishes nothing.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=liveEdit :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 8080\n"
 *         + "read-only maximum = 100\n");
 * config.edit(tx -> {
 *     tx.set("server.host", "example.test");
 *     tx.set("server.port", 8443);
 * });
 * final XiniEditResult refused = config.tryEdit(tx -> tx.set("server.maximum", 200));
 * return List.of(config.getString("server.host"), config.getInt("server.port"),
 *         config.unsavedChanges().size(), refused.codes());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Change notifications</h2>
 * A listener is told about every published state in which at least one key differs from the state before it, with both
 * states, the cause and the changed paths.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=changeListener :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 8080\n"
 *         + "[log]\nlevel = info\n");
 * final List<String> seen = new ArrayList<>();
 * final XiniSubscription subscription = config.onChange("server", change -> seen.add(
 *         change.cause() + " " + change.changedPaths() + " "
 *                 + change.previous().getInt("server.port") + " -> " + change.current().getInt("server.port")));
 * config.set("server.port", 9090);
 * config.edit(tx -> tx.set("log.level", "debug"));
 * subscription.close();
 * config.set("server.port", 9091);
 * return List.copyOf(seen);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Notifications are delivered one at a time in publication order, after the writer lock was released:
 * <ul>
 * <li>By default they run on a thread that writes. The writing thread delivers its own change before the write returns,
 * unless another thread is already delivering for this configuration. In that case the write returns at once, possibly
 * before its notification ran, and the other thread delivers it as well. A slow listener delays no other writer, but
 * keeps the delivering thread until no change waits.</li>
 * <li>With {@link XiniLoader.Builder#listenerExecutor(java.util.concurrent.Executor)} they run as tasks of an
 * executor.</li>
 * <li>By the time a listener runs, this configuration may already be newer than the change it receives. The change
 * holds the matching snapshots.</li>
 * <li>A listener may write. Its write returns first, and the notification follows after the current one has gone to all
 * its listeners. A listener must not wait for a later notification, and one that writes on every call keeps the
 * delivering thread busy without end.</li>
 * <li>An exception of a listener goes to the uncaught-exception handler of the delivering thread. The write it followed
 * has succeeded and returns normally.</li>
 * <li>The number of waiting notifications is not limited. Listeners that are slower than the writers for a long time
 * cost memory.</li>
 * </ul>
 *
 * <h2>Saving</h2>
 * A save writes the edited lines into the files that define the keys. Everything else in those files stays as it is,
 * byte for byte. Files are written one after another, each one completely or not at all. Before the first one is
 * touched, every file that will be written is compared with the version that was loaded. The other files are not read
 * again: the check of the new content takes them as they were loaded, and {@link #isStale()} tells whether one of them
 * changed.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=liveSave :
 * final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
 *         "#xini 1\n[server]\nport = 8080 ; behind the proxy\n");
 * final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
 * config.set("server.port", 9090);
 * final XiniSaveResult preview = config.previewSave();
 * config.save();
 * return List.of(preview.files().getFirst().edits().getFirst().replacement(),
 *         files.text("app.xini"), config.hasUnsavedChanges());
 * }
 * <!-- @formatter:on -->
 *
 * <p>When a file changed in the meantime, {@link #save()} throws a {@link XiniSaveConflictException} and writes
 * nothing. When writing fails after the first of several files, the changes of the written files are saved and all
 * others stay unsaved; {@link XiniSaveException#result()} says which is which, and a later save writes the rest.
 *
 * <p>{@link #reload()} reads the files again. The state changes only if all of them can be loaded, and
 * {@link ReloadOptions} decides which changes of the application stay.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=liveReload :
 * final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
 *         "#xini 1\n[server]\nhost = localhost\nport = 8080\n");
 * final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
 * config.set("server.port", 9090);
 * files.put("app.xini", "#xini 1\n[server]\nhost = example.test\nport = 8080\n");
 * final boolean stale = config.isStale();
 * final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());
 * return List.of(stale, result.changedPaths().toString(), config.getString("server.host"),
 *         config.getInt("server.port"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Configurations and their views are thread-safe. Readers do not take the writer lock and can continue while another
 * thread waits to write. Writes and edit callbacks are serialized. Callers must not depend on repeated reads observing
 * the same revision unless they first retain {@link #snapshot()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniConfig extends XiniLiveSection {

    /**
     * Returns an immutable view of the current published state.
     *
     * @return the current snapshot
     */
    @NotNull
    XiniSnapshot snapshot();

    /**
     * Applies an atomic group of candidate changes or rethrows its failure unchanged.
     *
     * <p>The callback runs while this configuration's writer lock is held. A nested call on the same callback thread
     * joins the open transaction. The supplied transaction is invalid after the callback returns.
     *
     * @param changes synchronous transaction callback
     * @throws NullPointerException if {@code changes} is {@code null}
     * @throws RuntimeException if the callback or a transaction operation throws
     */
    @Blocking
    void edit(@NotNull final Consumer<? super XiniTransaction> changes);

    /**
     * Applies an atomic group and captures an escaping failure raised by a transaction operation.
     *
     * <p>An exception created independently by the callback is rethrown even when it is a {@link XiniException}. A
     * callback that catches a refused write can continue and commit its other candidate changes.
     *
     * @param changes synchronous transaction callback
     * @return publication result or captured transaction failure
     * @throws NullPointerException if {@code changes} is {@code null}
     * @throws RuntimeException if the callback throws an exception not raised by this transaction
     */
    @NotNull
    @CheckReturnValue
    @Blocking
    XiniEditResult tryEdit(@NotNull final Consumer<? super XiniTransaction> changes);

    /**
     * Reports whether at least one persistent change awaits saving.
     *
     * @return whether the pending source-edit log is non-empty
     */
    boolean hasUnsavedChanges();

    /**
     * Returns paths of persistent changes in first-change order.
     *
     * @return immutable absolute path list; volatile changes are excluded
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> unsavedChanges();

    /**
     * Discards every pending persistent change while retaining volatile changes.
     *
     * <p>An empty pending log is a no-op and does not advance the revision.
     */
    @Blocking
    void discardChanges();

    /**
     * Writes every unsaved change with the options of the loader.
     *
     * <p>Equivalent to {@link #save(XiniSaveOptions)} with the options given to
     * {@link XiniLoader.Builder#saveOptions(XiniSaveOptions)}, or the default options.
     *
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniSaveConflictException if a file is no longer the one that was loaded
     * @throws XiniSaveException if the changed files would not load, or a file could not be written
     * @throws XiniCancelledException if the host cancels the operation or a wait for a file is interrupted
     */
    @Blocking
    void save();

    /**
     * Writes every unsaved change into the files it belongs to.
     *
     * <p>Without unsaved changes nothing happens, and no file is opened. Volatile changes are never written.
     *
     * <p>After a successful save the current values are the same as before, so the revision stays and no listener is
     * called. The configuration continues with the saved content as its loaded content. Content of a source created
     * from text or bytes is saved inside this configuration; the {@link XiniSource} does not change.
     *
     * <p>Before the first file is written, the new content of all files is checked as a load would check it, with the
     * schema of the loader. If a load would fail, nothing is written, whatever the options say about conflicts, and
     * every change stays unsaved. {@code set} does not ask the schema: several changes may be needed until a
     * configuration is valid again.
     *
     * <p>A failed save loses no change: what is not in a file is still unsaved. If only some of the files could be
     * written, the stored files can be a combination that the schema refuses, until a later save writes the rest.
     *
     * <p>Other writers of this configuration wait while files are written; readers do not. Nobody waits for the check,
     * so a schema check may use this configuration. If it changes meanwhile, the save starts again with the new state
     * and gives up after several rounds, with nothing written.
     *
     * <p>An interrupted thread ends a wait for a file in use. Then the call throws, also
     * {@link #trySave(XiniSaveOptions)}, and the interrupt flag is set; the changes of files that were written before
     * are saved, all others stay unsaved.
     *
     * <p>A merging save ({@link XiniSaveOptions.Conflict#MERGE}) that finds a changed file loads all files again,
     * applies the unsaved and the volatile changes to them, and writes the result. The changes of this configuration
     * win over those in the file for the same key. Values that others changed become current, and listeners are called
     * as after a {@link #reload() reload}. If the files do not load, a change no longer applies to them, or a file
     * changes once more in the meantime, nothing is written and this configuration stays as it was. A deleted file is
     * a conflict and is not created again.
     *
     * <p>If the path of a file to be written, or of a file that includes it, is a symbolic link that leads to another
     * file now, that is a conflict too. The earlier file is never written then. A merging save loads the new files and
     * writes there; {@link XiniSaveOptions.Conflict#OVERWRITE} refuses, because nobody has read the new file.
     *
     * @param options reaction to conflicts, comment handling and write policy
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniSaveConflictException if a file is no longer the one that was loaded
     * @throws XiniSaveException if the changed files would not load, or a file could not be written
     * @throws XiniCancelledException if the host cancels the operation or a wait for a file is interrupted
     */
    @Blocking
    void save(@NotNull final XiniSaveOptions options);

    /**
     * Writes every unsaved change with the options of the loader and returns failures as data.
     *
     * @return what happened to every file with unsaved changes
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniCancelledException if the host cancels the operation or a wait for a file is interrupted
     * @see #save(XiniSaveOptions)
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniSaveResult trySave();

    /**
     * Writes every unsaved change and returns failures as data.
     *
     * @param options reaction to conflicts, comment handling and write policy
     * @return what happened to every file with unsaved changes
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniCancelledException if the host cancels the operation or a wait for a file is interrupted
     * @see #save(XiniSaveOptions)
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniSaveResult trySave(@NotNull final XiniSaveOptions options);

    /**
     * Describes what {@link #save()} would write now, without writing.
     *
     * <p>The files themselves are not read, so a conflict or a missing write permission is not found here. Content that
     * a load would refuse is found: then the result has the errors. Files that would be written have the status
     * {@link XiniSaveResult.Status#NOT_ATTEMPTED}. Inside an {@code edit} callback the preview shows the state before
     * the edit.
     *
     * @return edits and hashes of every file with unsaved changes; the text of secret keys is masked
     */
    @NotNull
    @CheckReturnValue
    XiniSaveResult previewSave();

    /**
     * Writes the root file with its unsaved changes to another file.
     *
     * <p>Only the root file is written: included files are not copied, and changes in them are not part of the result.
     * An existing file is replaced. The configuration still belongs to the files it was loaded from, and every change
     * stays unsaved. Comment handling and write policy are those of the loader's save options.
     *
     * <p>The new content of the root file is checked first as a load would check it, with the schema of the loader and
     * the included files without their unsaved changes. If a load would fail, nothing is written. A root file that
     * includes by a relative path can only be written into its own directory; elsewhere the paths would lead to other
     * files or to none.
     *
     * @param file destination on the default file system; its directory must exist
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} belongs to another file system, or is one of the files this
     * configuration was loaded from, also when a link leads there
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniSaveException if the new content would not load, or the file could not be written
     * @throws XiniCancelledException if the host cancels the operation or a wait for a file is interrupted
     */
    @Blocking
    void saveTo(@NotNull final Path file);

    /**
     * Reads the files again and forgets every change made by the application.
     *
     * <p>Equivalent to {@link #reload(ReloadOptions)} with {@link ReloadOptions#defaults()}.
     *
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniLoadException if the files cannot be loaded; the configuration stays as it was
     * @throws XiniCancelledException if the token of the host cancels the reload; the configuration stays as it was
     */
    @Blocking
    void reload();

    /**
     * Reads the files again and replaces the state of this configuration.
     *
     * <p>The files are loaded completely, with the settings and the schema of the loader, before anything changes. If
     * one is missing, unreadable or wrong, the configuration stays exactly as it was, with its values, unsaved changes
     * and volatile changes. Readers never see a state in between, and a retained {@link XiniSnapshot} keeps its values.
     *
     * <p>A source created from text or bytes is read as it was last saved by this configuration.
     *
     * <p>A listener is called once, with the cause {@code RELOAD}, when at least one key differs. If the files and the
     * kept changes are the same as before, nothing is published and the revision stays.
     *
     * @param options changes of the application to keep
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniLoadException if the files cannot be loaded; the configuration stays as it was
     * @throws XiniCancelledException if the token of the host cancels the reload; the configuration stays as it was
     */
    @Blocking
    void reload(@NotNull final ReloadOptions options);

    /**
     * Reads the files again, forgets every change made by the application, and returns failures as data.
     *
     * @return what changed, or the diagnostics of the files
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @see #reload()
     * @throws XiniCancelledException if the token of the host cancels the reload; the configuration stays as it was
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniReloadResult tryReload();

    /**
     * Reads the files again and returns failures as data.
     *
     * @param options changes of the application to keep
     * @return what changed and which changes were not kept, or the diagnostics of the files
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @see #reload(ReloadOptions)
     * @throws XiniCancelledException if the token of the host cancels the reload; the configuration stays as it was
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniReloadResult tryReload(@NotNull final ReloadOptions options);

    /**
     * Compares the loaded files with what is stored now.
     *
     * <p>The content counts, not the modification time. A file that is missing or cannot be read is stale. Class-path
     * resources are not compared. Unsaved changes do not make a configuration stale.
     *
     * <p>A file is also stale if a symbolic link on the way to it leads to another file now. A file that this
     * configuration is just writing is not.
     *
     * <p>No thread watches the files. An application that wants to react to changes asks when it suits it and
     * reloads.
     *
     * @return whether at least one file is no longer the one that was loaded or last saved
     * @throws XiniCancelledException if the thread is interrupted
     */
    @Blocking
    boolean isStale();

    /**
     * Returns the text and the syntax tree of the root file with the unsaved changes applied.
     *
     * <p>Equivalent to {@link #document(XiniFile)} with the first of the files of {@link #snapshot()}.
     *
     * @return immutable document
     * @throws XiniSaveException if an unsaved change cannot be written into its file
     */
    @NotNull
    @ApiStatus.Experimental
    XiniDocument document();

    /**
     * Returns the text and the syntax tree of one loaded file with the unsaved changes applied.
     *
     * <p>The document is the way to edit what {@code set} does not reach: comments, the order of keys, sections and
     * header directives. It is a copy: later changes of this configuration do not appear in it. Volatile changes are
     * never part of it. The text of secret keys is, so a document must not be logged. Nothing is read from disk.
     *
     * @param file file of this configuration, also one of an earlier state
     * @return immutable document
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} does not belong to this configuration; a file in memory of
     * another configuration does not, even if it has the same name
     * @throws XiniSaveException if an unsaved change cannot be written into its file
     * @see #saveDocument(XiniDocument)
     */
    @NotNull
    @ApiStatus.Experimental
    XiniDocument document(@NotNull final XiniFile file);

    /**
     * Writes an edited document into its file and continues with the new content.
     *
     * <p>The document must come from {@link #document()} or {@link #document(XiniFile)}. It is checked before it is
     * written, as a load of all files would check it, with the schema of the loader. If a load would fail, nothing is
     * written and this configuration stays as it was. Only the file of the document is written. A document without any
     * change writes nothing.
     *
     * <p>If the file is no longer the one the document was made from, nothing is written: take a new document and
     * repeat the edit. The loader's save options apply with two exceptions: a document is never merged, and
     * {@link XiniSaveOptions.Conflict#OVERWRITE} replaces what other programs wrote, but not what this configuration
     * saved or loaded after the document was taken.
     *
     * <p>The document already contains the unsaved changes of its file. They are saved with it, or given up where the
     * edit took them back. A removal that also concerns other files stays unsaved for those. Volatile changes, the
     * unsaved changes of other files, and changes made after the document was taken stay. If the edit and one of the
     * changes that stay give the same key different values, nothing is written, because one of them would be lost:
     * discard that change with {@code reset}, or take a new document. The same holds if a change no longer applies,
     * for example because the document removed its key.
     *
     * <p>Listeners are called once as after a {@link #reload() reload}. As with {@link #save(XiniSaveOptions)}, nobody
     * waits for the check, and the operation starts again if this configuration changes meanwhile.
     *
     * @param document edited document of one file of this configuration
     * @throws NullPointerException if {@code document} is {@code null}
     * @throws IllegalArgumentException if the document was parsed from text without a file, or its file does not belong
     * to this configuration
     * @throws IllegalStateException inside an {@code edit} callback of this configuration
     * @throws XiniSaveConflictException if the file is no longer the one the document was made from
     * @throws XiniSaveException if the files would not load with the document, an unsaved change contradicts it or no
     * longer applies, or the file could not be written
     * @throws XiniCancelledException if the host cancels the operation or a wait for a file is interrupted
     */
    @Blocking
    @ApiStatus.Experimental
    void saveDocument(@NotNull final XiniDocument document);

    /**
     * Returns the loader that created this configuration.
     *
     * @return immutable loader, usable to load the same or other files with the same settings
     */
    @NotNull
    XiniLoader loader();

    /**
     * Registers a listener for every change of this configuration.
     *
     * <p>The listener receives the changes published after its registration. A change published before is not
     * delivered, even if it still waits for other listeners. A thread that registers first and then takes
     * {@link #snapshot()} misses nothing: a change not contained in that snapshot is reported. Listeners are called in
     * registration order, and a listener registered twice is called twice. They are held strongly until the
     * subscription is closed.
     *
     * @param listener listener to call
     * @return subscription that ends the registration
     * @throws NullPointerException if {@code listener} is {@code null}
     * @see XiniChangeListener
     */
    @NotNull
    @NonBlocking
    XiniSubscription onChange(@NotNull final XiniChangeListener listener);

    /**
     * Registers a listener for changes of keys at or below a path.
     *
     * <p>The path is compared by whole segments as in
     * {@link de.splatgames.aether.xini.event.XiniChange#affects(String)}. It need not name an existing key or section;
     * the empty string selects every change. A matching change is reported completely, including changed paths outside
     * the prefix. Everything else is as for {@link #onChange(XiniChangeListener)}.
     *
     * @param pathPrefix absolute dotted path
     * @param listener listener to call
     * @return subscription that ends the registration
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code pathPrefix} is malformed
     */
    @NotNull
    @NonBlocking
    XiniSubscription onChange(@NotNull final String pathPrefix, @NotNull final XiniChangeListener listener);
}
