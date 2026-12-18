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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.internal.state.StateDiff;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.PendingChange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Remembers which text and which unsaved changes a document contained when it was handed out.
 *
 * <p>An edited document shows its new text only. To tell an edit from a change that was in the text already, a save has
 * to know the text before the edit. A document keeps its file image through every edit, so each document handed out
 * gets an image object of its own, and that object is the key here. An entry lives as long as its document.
 *
 * <h2>Thread safety</h2>
 * All methods may be called on any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TakenDocuments {

    /**
     * Contents by the image of the document.
     */
    @NotNull
    private final Map<Key, Taken> contents = new HashMap<>();

    /**
     * Keys whose documents are gone.
     */
    @NotNull
    private final ReferenceQueue<XiniFileImage> gone = new ReferenceQueue<>();

    /**
     * Creates an empty memory.
     */
    TakenDocuments() {
    }

    /**
     * Creates a document and remembers what it contains.
     *
     * <p>The bytes of a file that its charset cannot reproduce are not available. Such a file cannot be saved, so its
     * document is handed out as it was loaded and is not remembered.
     *
     * @param loaded document of the load
     * @param options options of the load
     * @param pending unsaved changes of all files
     * @param text text with the changes, or null when no change belongs to this file
     * @return document with an image object that no other document has
     */
    @NotNull
    XiniDocument remember(@NotNull final XiniDocument loaded, @NotNull final XiniLoadOptions options,
                          @NotNull final ChangeLog pending, @Nullable final String text) {
        final XiniFileImage image = Objects.requireNonNull(loaded.image(), "image of a loaded file");
        final XiniFileImage own = copy(image);
        if (!own.equals(image)) {
            return text == null ? loaded : loaded.withText(text, Cancellation.NONE);
        }
        final XiniDocument plain = XiniDocument.parse(own, loaded.unit(), options, Cancellation.NONE);
        final XiniDocument document = text == null ? plain : plain.withText(text, Cancellation.NONE);
        synchronized (this.contents) {
            this.forget();
            this.contents.put(new Key(own, this.gone), new Taken(document.text(), pending));
        }
        return document;
    }

    /**
     * Finds what a document contained when it was handed out.
     *
     * @param document document with a file image, edited or not
     * @return remembered content; for an unknown document the text of its file without any change
     */
    @NotNull
    Taken find(@NotNull final XiniDocument document) {
        final XiniFileImage image = Objects.requireNonNull(document.image(), "image of a planned document");
        synchronized (this.contents) {
            this.forget();
            final Taken found = this.contents.get(new Key(image, null));
            return found != null ? found : new Taken(image.text().asString(), ChangeLog.empty());
        }
    }

    /**
     * Removes the entries whose documents are gone. The caller holds the lock.
     */
    private void forget() {
        for (Reference<? extends XiniFileImage> key = this.gone.poll(); key != null; key = this.gone.poll()) {
            this.contents.remove(key);
        }
    }

    /**
     * Creates an equal image that is another object.
     *
     * @param image image of a loaded file
     * @return image of the same text, equal unless the charset does not reproduce the bytes of the file
     */
    @NotNull
    private static XiniFileImage copy(@NotNull final XiniFileImage image) {
        final byte[] mark = image.mark();
        final byte[] encoded = image.charset().canEncode()
                ? image.text().asString().getBytes(image.charset()) : new byte[0];
        final byte[] bytes = new byte[mark.length + encoded.length];
        System.arraycopy(mark, 0, bytes, 0, mark.length);
        System.arraycopy(encoded, 0, bytes, mark.length, encoded.length);
        return XiniFileImage.ofBytes(image.resource(), image.origin(), bytes,
                new LoadResult.Loaded(image.text(), image.charset(), false));
    }

    /**
     * Holds the content of one document before any edit.
     *
     * @param text text that was handed out
     * @param pending unsaved changes of all files at that time
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Taken(@NotNull String text, @NotNull ChangeLog pending) {

        /**
         * Reports whether the text of the document contained an unsaved change.
         *
         * @param change current change
         * @param resource file of the document
         * @return whether the same change was pending for this file
         */
        boolean contains(@NotNull final PendingChange change, @NotNull final ResourceId resource) {
            final PendingChange earlier = this.pending.find(change.path());
            return earlier != null && StateDiff.sameValue(earlier.value(), change.value())
                    && earlier.targets().stream().anyMatch(target -> target.file().equals(resource));
        }

        /**
         * Reports whether a document is the loaded file without any edit or change.
         *
         * @param document document that was handed out with this content
         * @return whether there is nothing to save
         */
        boolean isUntouched(@NotNull final XiniDocument document) {
            final XiniFileImage image = Objects.requireNonNull(document.image(), "image of a planned document");
            return document.text().equals(this.text) && image.text().asString().equals(this.text);
        }
    }

    /**
     * Identifies one image object without keeping it alive.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Key extends WeakReference<XiniFileImage> {

        /**
         * Identity hash, which stays available when the image is gone.
         */
        private final int hash;

        /**
         * Creates a key.
         *
         * @param image image object
         * @param queue queue that learns when the image is gone, or null for a lookup
         */
        private Key(@NotNull final XiniFileImage image, @Nullable final ReferenceQueue<XiniFileImage> queue) {
            super(image, queue);
            this.hash = System.identityHashCode(image);
        }

        /**
         * Compares the image objects, not their content.
         *
         * @param other other key
         * @return whether both name the same living object, or are the same key
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            if (this == other) {
                return true;
            }
            final XiniFileImage image = this.get();
            return image != null && other instanceof final Key key && key.refersTo(image);
        }

        /**
         * Returns the identity hash of the image.
         *
         * @return hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
    }
}
