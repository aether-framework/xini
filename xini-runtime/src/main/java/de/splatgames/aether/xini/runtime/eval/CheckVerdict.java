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
package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Judges the outcome of a check and describes a failed check by the values it read.
 *
 * <p>A check passes when its outcome is the boolean {@code true} or nothing, which is how a body of type
 * {@code Result<(), E>} that is {@code Ok(())} ends when it is not compiled as a check. A check fails with
 * {@code XINI3022} when its outcome is {@code false} or a returned error, or when its body raised {@code XINI3022}
 * itself. That failure carries one note per key the check read, in the order it read them: {@code `key` = value}, with
 * {@code ***} for a secret value, a value cut at {@value #MAX_VALUE_TEXT} characters, and at most
 * {@value #MAX_NOTES} notes. Any other trap is the check's own failure and is returned unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class CheckVerdict {

    /**
     * Greatest number of read keys a failure names.
     */
    public static final int MAX_NOTES = 16;

    /**
     * Greatest number of characters of one value a note shows.
     */
    public static final int MAX_VALUE_TEXT = 200;

    /**
     * Text that stands for a secret value.
     */
    @NotNull
    private static final String MASK = "***";

    /**
     * No instances.
     */
    private CheckVerdict() {
    }

    /**
     * Judges the outcome of one check.
     *
     * @param check path of the check
     * @param outcome what running the check yielded
     * @param cells memo cells of the state the check ran against; they give the values of the keys it read
     * @return {@code null} if the check passed, otherwise its failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static ScriptFailure of(@NotNull final XiniPath check, @NotNull final ScriptOutcome outcome,
                                   @NotNull final ComputedCells cells) {
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(cells, "cells");
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value() instanceof final XiniValue.Bool bool && !bool.value()
                    ? failed(check, outcome, cells, "the check is false") : null;
            case ScriptOutcome.Nothing _ -> null;
            case ScriptOutcome.ReturnedError error -> failed(check, outcome, cells,
                    outcome.isSecret() ? "the check returned an error" : cut(error.error().text()));
            case ScriptOutcome.Trapped trapped -> XiniRuntimeCodes.CHECK_FAILED.equals(trapped.failure().code())
                    ? noted(trapped.failure(), outcome.reads(), cells) : trapped.failure();
        };
    }

    /**
     * Builds the failure of a check whose outcome carries no diagnostic.
     *
     * @param check path of the check
     * @param outcome the outcome
     * @param cells memo cells of the state
     * @param message why the check failed
     * @return the failure, without a location
     */
    @NotNull
    private static ScriptFailure failed(@NotNull final XiniPath check, @NotNull final ScriptOutcome outcome,
                                        @NotNull final ComputedCells cells, @NotNull final String message) {
        final XiniRuntimeCodes code = XiniRuntimeCodes.CHECK_FAILED;
        final Diagnostic diagnostic = Diagnostic.builder(code, code.message(Arg.code("path", check.toString()),
                Arg.text("message", message))).build();
        return noted(ScriptFailure.of(code, diagnostic).withKeyChain(List.of(check)), outcome.reads(), cells);
    }

    /**
     * Adds a note per read key to a failed check.
     *
     * @param failure the failure of the check
     * @param reads keys the check read, in the order it read them
     * @param cells memo cells of the state
     * @return a failure with the same code, message, location, calls and key chain, and the notes
     */
    @NotNull
    private static ScriptFailure noted(@NotNull final ScriptFailure failure, @NotNull final List<XiniPath> reads,
                                       @NotNull final ComputedCells cells) {
        Diagnostic diagnostic = failure.diagnostic();
        final int shown = Math.min(reads.size(), MAX_NOTES);
        for (int index = 0; index < shown; index++) {
            diagnostic = diagnostic.withNote(Note.note(describe(reads.get(index), cells)));
        }
        if (reads.size() > shown) {
            diagnostic = diagnostic.withNote(Note.note("and " + (reads.size() - shown) + " more keys"));
        }
        return ScriptFailure.of(failure.code(), diagnostic).withKeyChain(failure.keyChain());
    }

    /**
     * Describes the value of one key a check read.
     *
     * @param key the key
     * @param cells memo cells of the state
     * @return {@code `key` = value}, or why there is no value to show
     */
    @NotNull
    private static String describe(@NotNull final XiniPath key, @NotNull final ComputedCells cells) {
        final String name = '`' + key.toString() + '`';
        final ConfigurationView.Entry entry = cells.view().entry(key);
        if (entry == null) {
            return name + " has no value";
        }
        if (entry.secret()) {
            return name + " = " + MASK;
        }
        if (!entry.isComputed()) {
            final XiniValue value = entry.payload();
            return value == null ? name + " has no value" : name + " = " + cut(value.text());
        }
        return switch (cells.settled(key)) {
            case null -> name + " is not evaluated";
            case ComputedCell.Value cell when cell.isSecret() -> name + " = " + MASK;
            case ComputedCell.Value cell -> cell.value() == null ? name + " has no value"
                    : name + " = " + cut(cell.value().text());
            case ComputedCell.Failed _ -> name + " failed";
        };
    }

    /**
     * Cuts the text of a value for a note.
     *
     * @param text the text
     * @return at most {@link #MAX_VALUE_TEXT} characters, never half of a surrogate pair, marked when cut
     */
    @NotNull
    private static String cut(@NotNull final String text) {
        if (text.length() <= MAX_VALUE_TEXT) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(MAX_VALUE_TEXT - 1)) ? MAX_VALUE_TEXT - 1
                : MAX_VALUE_TEXT;
        return text.substring(0, end) + "...";
    }
}
