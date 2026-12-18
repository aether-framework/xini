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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.effect.BodyEffects;
import de.splatgames.aether.xini.script.internal.effect.EffectNodes;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Holds the facts of one slice of the scripts of a file, in the order of its subjects.
 *
 * <p>The audit of a file needs the direct uses of each of its scripts and the effects through their calls. Demanding
 * the facts of each script from the file's own execution would record one dependency per script, and a file may hold
 * a million keys, more than one execution may record. The file therefore demands its scripts in slices of
 * {@link #SLICE}, and each slice demands the facts of its scripts and the effects of the load once.
 *
 * @param facts the facts, one per subject of the slice
 * @author Erik Pförtner
 * @since 0.1.0
 */
record AuditFacts(@NotNull List<Facts> facts) {

    /**
     * Number of scripts in one slice.
     */
    static final int SLICE = EffectNodes.SLICE;

    /**
     * Copies the list.
     *
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    AuditFacts {
        facts = List.copyOf(facts);
    }

    /**
     * Collects the facts of one slice.
     *
     * @param context active query context
     * @param key the subjects of the slice
     * @return the facts in the order of the subjects
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static AuditFacts slice(@NotNull final QueryContext context, @NotNull final Key key) {
        final ScriptEffects effects = context.get(XiniScriptQueries.SCRIPT_EFFECTS, key.load());
        final Cancellation cancellation = context.cancellation();
        final List<Facts> result = new ArrayList<>(key.subjects().size());
        for (final Subject subject : key.subjects()) {
            AuditBuilder.poll(cancellation, result.size());
            final KeyDefinition definition = subject.definition();
            final BodyEffects body;
            final EffectSet transitive;
            if (definition != null) {
                body = context.get(KeyQueries.KEY_EFFECTS, definition);
                transitive = effects.of(definition);
            } else {
                final ItemRef item = Objects.requireNonNull(subject.item(), "item");
                body = context.get(KeyQueries.ITEM_EFFECTS, item);
                transitive = effects.of(item);
            }
            final Set<XiniPath> writes = new TreeSet<>();
            for (final BodyEffects.Write write : body.writes()) {
                writes.add(write.path());
            }
            result.add(new Facts(List.copyOf(new TreeSet<>(body.hosts())),
                    List.copyOf(new TreeSet<>(body.capabilities())), List.copyOf(writes), body.symbols(),
                    transitive));
        }
        return new AuditFacts(result);
    }

    /**
     * Names one script whose facts a slice collects: a definition of a section script or an item.
     *
     * @param definition the definition of a computed value, section function or check, or {@code null}
     * @param item the function or method of a {@code script} block, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Subject(@Nullable KeyDefinition definition, @Nullable ItemRef item) {

        /**
         * Requires exactly one of the two.
         *
         * @throws IllegalArgumentException if both or neither are given
         */
        @SuppressWarnings("RequireJavadocComplete")
        Subject {
            if ((definition == null) == (item == null)) {
                throw new IllegalArgumentException("a subject is a definition or an item");
            }
        }

        /**
         * Returns the load of the subject.
         *
         * @return the load
         */
        @NotNull
        LoadKey load() {
            return this.definition != null ? this.definition.file().load()
                    : Objects.requireNonNull(this.item, "item").file().load();
        }
    }

    /**
     * Identifies one slice by its subjects, all of one load.
     *
     * @param subjects one to {@link #SLICE} subjects
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Key(@NotNull List<Subject> subjects) {

        /**
         * Copies the list and checks its size.
         *
         * @throws NullPointerException if the list or an element is {@code null}
         * @throws IllegalArgumentException if the list is empty or longer than a slice
         */
        @SuppressWarnings("RequireJavadocComplete")
        Key {
            subjects = List.copyOf(subjects);
            if (subjects.isEmpty() || subjects.size() > SLICE) {
                throw new IllegalArgumentException("a slice holds one to " + SLICE + " subjects");
            }
        }

        /**
         * Returns the load of the subjects.
         *
         * @return the load
         */
        @NotNull
        LoadKey load() {
            return this.subjects.getFirst().load();
        }
    }

    /**
     * Holds what one script does itself and through its calls.
     *
     * @param hosts the host functions that the body calls, distinct and sorted
     * @param capabilities the capabilities that the body uses, distinct and sorted
     * @param writes the keys that the body writes, distinct and in path order
     * @param symbols the preprocessor symbols that the body reads, distinct and sorted
     * @param effects the effects of the script through all of its calls
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Facts(@NotNull List<String> hosts, @NotNull List<String> capabilities, @NotNull List<XiniPath> writes,
                 @NotNull List<String> symbols, @NotNull EffectSet effects) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Facts {
            hosts = List.copyOf(hosts);
            capabilities = List.copyOf(capabilities);
            writes = List.copyOf(writes);
            symbols = List.copyOf(symbols);
            Objects.requireNonNull(effects, "effects");
        }
    }
}
