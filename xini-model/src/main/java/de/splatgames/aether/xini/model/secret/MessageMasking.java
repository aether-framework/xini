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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Decides whether the messages of a load mask what a {@code secret} key holds.
 *
 * <p>They do, unless the load says otherwise: a program or a terminal that shows a message must not show a secret. The
 * editor shows the file itself, so its load sets {@link #SHOWN_IN_FULL} and its messages read as they would without
 * the word {@code secret}. The switch is an input of the query evaluator and no part of
 * {@link de.splatgames.aether.xini.model.load.XiniLoadOptions}, so a load of the library cannot turn it on. It changes
 * messages only, never a value of the load.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class MessageMasking {

    /**
     * Set to {@code true} by a load whose messages are shown beside the file itself. An evaluator without this input
     * masks.
     */
    @NotNull
    public static final InputDef<LoadKey, Boolean> SHOWN_IN_FULL = InputDef.of("xini.model.messagesShownInFull");

    /**
     * Answers whether a report about an expression over several lines keeps the start of the expression as the start
     * of its mark. {@code true} for a load that masks secrets and whose files hold the word {@code secret} or one close
     * to it: where a part inside an expression starts depends on the length of the literals before it.
     */
    @NotNull
    public static final QueryDef<LoadKey, Boolean> MARKS_KEEP_STARTS =
            QueryDef.of("xini.model.marksKeepStarts", MessageMasking::marksKeepStarts);

    /**
     * Prevents construction of the utility class.
     */
    private MessageMasking() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns whether the messages of a load mask secrets.
     *
     * @param context active query context
     * @param load the load
     * @return {@code false} only for a load that sets {@link #SHOWN_IN_FULL}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean masks(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(load, "load");
        return !Boolean.TRUE.equals(context.inputOrNull(SHOWN_IN_FULL, load));
    }

    /**
     * Computes {@link #MARKS_KEEP_STARTS}.
     *
     * @param context active query context
     * @param load the load
     * @return whether marks keep their start
     */
    @NotNull
    private static Boolean marksKeepStarts(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        return masks(context, load) && SecretReports.mentionsSecret(
                context.get(XiniModelQueries.SOURCE_GRAPH, load), context.cancellation());
    }
}
