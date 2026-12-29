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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * The statuses of {@link ExitStatus} that each {@code xini} command can return, declared once per command.
 *
 * <p>The help of each command names exactly these statuses, and the help of {@code xini} names those that any
 * command returns. {@link #FORMAT} and {@link #MIGRATE} return {@link ExitStatus#INPUT_ERRORS}, which {@code check}
 * and {@code export} report as their findings instead; {@link #EXPLAIN} reads no file and is not cancelled.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum CommandStatuses {

    /**
     * {@code xini check}.
     */
    CHECK("check", EnumSet.of(ExitStatus.SUCCESS, ExitStatus.FINDINGS, ExitStatus.USAGE, ExitStatus.UNREADABLE,
            ExitStatus.INTERNAL_ERROR, ExitStatus.CANCELLED)),

    /**
     * {@code xini export}.
     */
    EXPORT("export", EnumSet.of(ExitStatus.SUCCESS, ExitStatus.FINDINGS, ExitStatus.USAGE, ExitStatus.UNREADABLE,
            ExitStatus.INTERNAL_ERROR, ExitStatus.CANCELLED)),

    /**
     * {@code xini format}.
     */
    FORMAT("format", EnumSet.allOf(ExitStatus.class)),

    /**
     * {@code xini migrate}.
     */
    MIGRATE("migrate", EnumSet.allOf(ExitStatus.class)),

    /**
     * {@code xini explain}.
     */
    EXPLAIN("explain", EnumSet.of(ExitStatus.SUCCESS, ExitStatus.FINDINGS, ExitStatus.USAGE,
            ExitStatus.INTERNAL_ERROR));

    /**
     * The command word.
     */
    @NotNull
    private final String command;

    /**
     * The statuses the command can return.
     */
    @NotNull
    private final Set<ExitStatus> statuses;

    /**
     * Declares a command's statuses.
     *
     * @param command the command word
     * @param statuses the statuses the command can return
     */
    CommandStatuses(@NotNull final String command, @NotNull final EnumSet<ExitStatus> statuses) {
        this.command = command;
        this.statuses = Collections.unmodifiableSet(statuses);
    }

    /**
     * Returns the command word, as typed after {@code xini}.
     *
     * @return the command word
     */
    @NotNull
    @Contract(pure = true)
    public String command() {
        return this.command;
    }

    /**
     * Returns the statuses the command can return.
     *
     * @return an unmodifiable set, in the order of {@link ExitStatus}
     */
    @NotNull
    @Contract(pure = true)
    public Set<ExitStatus> statuses() {
        return this.statuses;
    }

    /**
     * Returns the statuses that any command can return, which the help of {@code xini} names.
     *
     * @return an unmodifiable set, in the order of {@link ExitStatus}
     */
    @NotNull
    @Contract(pure = true)
    public static Set<ExitStatus> anyCommand() {
        final EnumSet<ExitStatus> all = EnumSet.noneOf(ExitStatus.class);
        for (final CommandStatuses command : values()) {
            all.addAll(command.statuses);
        }
        return Collections.unmodifiableSet(all);
    }
}
