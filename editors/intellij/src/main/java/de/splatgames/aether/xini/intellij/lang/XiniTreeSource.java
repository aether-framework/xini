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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.openapi.progress.ProcessCanceledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Parses the text of a file at the language level the language server chooses for it.
 *
 * <p>The messages of the parser are dropped: the language server reports them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLanguage
 */
final class XiniTreeSource {

    /**
     * Options of a XINI text. Scripts always have nodes: the IDE cannot know whether the application allows them.
     */
    @NotNull
    private static final XiniParseOptions OPTIONS =
            XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED);

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniTreeSource() {
    }

    /**
     * Parses a text.
     *
     * @param text complete text of the file
     * @param name name of the file, whose extension counts when the text has no version marker
     * @param library whether the text belongs to the XINI library
     * @param check called again and again while parsing; ends the work with a {@link ProcessCanceledException}
     * @return the root of a tree that holds every character of {@code text}
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws ProcessCanceledException if {@code check} throws it; the same instance
     */
    @NotNull
    static SyntaxNode parse(@NotNull final CharSequence text, @NotNull final String name, final boolean library,
                            @NotNull final Runnable check) {
        final SourceText source = SourceText.of(name, text.toString());
        final PlatformCancellation cancellation = new PlatformCancellation(check);
        try {
            return language(source, library)
                    .parse(SourceUnit.standalone(source), cancellation)
                    .tree()
                    .root();
        } catch (final CancelledException exception) {
            throw cancellation.reason == null ? exception : cancellation.reason;
        }
    }

    /**
     * Chooses the language level of a text.
     *
     * @param source text with the name of its file
     * @param library whether the text belongs to the XINI library
     * @return the language to parse with
     */
    @NotNull
    private static XiniLanguage language(@NotNull final SourceText source, final boolean library) {
        if (library) {
            return XiniLanguage.library();
        }
        final LevelDetection detection = XiniLanguage.detectLevel(source, null, source.name());
        return detection.level() == XiniLevel.INI ? XiniLanguage.ini()
                : XiniLanguage.xini(OPTIONS.forVersion(detection));
    }

    /**
     * Asks the platform whether the work is still wanted.
     *
     * <p>The parser has an exception of its own for the end of its work, so the platform's is kept for the caller.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class PlatformCancellation implements Cancellation {

        /**
         * Check that throws when the work is no longer wanted.
         */
        @NotNull
        private final Runnable check;

        /**
         * Exception of the check, or {@code null} as long as the work is wanted.
         */
        @Nullable
        private ProcessCanceledException reason;

        /**
         * Wraps a check of the platform.
         *
         * @param check check that throws when the work is no longer wanted
         */
        private PlatformCancellation(@NotNull final Runnable check) {
            this.check = check;
        }

        /**
         * Reports whether the check has thrown, now or before.
         *
         * @return {@code true} when the parser stops
         */
        @Override
        public boolean isCancelled() {
            if (this.reason == null) {
                try {
                    this.check.run();
                } catch (final ProcessCanceledException exception) {
                    this.reason = exception;
                }
            }
            return this.reason != null;
        }
    }
}
