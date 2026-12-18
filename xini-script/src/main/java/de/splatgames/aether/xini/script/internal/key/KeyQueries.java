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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.internal.effect.BodyEffects;
import de.splatgames.aether.xini.script.internal.effect.EffectNodes;
import de.splatgames.aether.xini.script.internal.effect.WriteGrants;
import de.splatgames.aether.xini.script.internal.graph.GraphNodes;
import de.splatgames.aether.xini.script.internal.graph.TypeOrder;
import de.splatgames.aether.xini.script.internal.item.OverrideKinds;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.WriteFacts;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the queries whose results only this module reads.
 *
 * <p>They separate what moves with every edit from what stays equal: the table of paths holds neither values nor
 * positions, and the script of a key is equal as long as its own text and position are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KeyQueries {

    /**
     * Functions and checks in the sections of one file, read from the document tree.
     */
    @NotNull
    public static final QueryDef<FileKey, SectionItems> SECTION_ITEMS =
            QueryDef.of("xini.script.sectionItems", KeyQueries::sectionItems);
    /**
     * Paths that the files of a load define, without values, types and positions.
     */
    @NotNull
    public static final QueryDef<LoadKey, KeyTable> KEY_TABLE =
            QueryDef.of("xini.script.keyTable", KeyTableBuilder::build);
    /**
     * Syntax of the script that one file defines at one path.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, KeyScript> KEY_SCRIPT =
            QueryDef.of("xini.script.keyScript", KeyScript::find);
    /**
     * Facts of one definition, with the error type for a computed value that declares no type.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, KeyFacts> KEY_OUTLINE =
            QueryDef.of("xini.script.keyOutline", KeyFactsBuilder::outline);
    /**
     * Order in which the types of computed values without a declared type can be found.
     */
    @NotNull
    public static final QueryDef<LoadKey, TypeOrder> KEY_ORDER =
            QueryDef.of("xini.script.keyOrder", TypeOrder::build);
    /**
     * Demands the types of a few levels of that order, after the levels below them.
     */
    @NotNull
    public static final QueryDef<TypeOrder.Layer, Boolean> TYPE_LAYER =
            QueryDef.of("xini.script.typeLayer", TypeOrder::demand);
    /**
     * Marks of one definition that restrict which scripts may write it.
     */
    @NotNull
    static final QueryDef<KeyDefinition, WriteFacts> WRITE_FACTS =
            QueryDef.of("xini.script.writeFacts", KeyFactsBuilder::writeFacts);
    /**
     * What the script of one definition does itself. A value elsewhere that changes does not reach it, so the analysis
     * of the whole load does not run again for it.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, BodyEffects> KEY_EFFECTS =
            QueryDef.of("xini.script.keyEffects", BodyEffects::ofKey);
    /**
     * What one function or method of a {@code script} block does itself.
     */
    @NotNull
    public static final QueryDef<ItemRef, BodyEffects> ITEM_EFFECTS =
            QueryDef.of("xini.script.itemEffects", BodyEffects::ofItem);
    /**
     * Every script of the files of a load that run scripts, in a fixed order.
     */
    @NotNull
    public static final QueryDef<LoadKey, EffectNodes> EFFECT_NODES =
            QueryDef.of("xini.script.effectNodes", EffectNodes::build);
    /**
     * The checked bodies and direct facts of one slice of those scripts, so that no execution records a dependency per
     * script of a large load.
     */
    @NotNull
    public static final QueryDef<EffectNodes.SliceKey, EffectNodes.Slice> EFFECT_SLICE =
            QueryDef.of("xini.script.effectSlice", EffectNodes::slice);
    /**
     * Every script that the dependency graph of a load is made of, in a fixed order.
     */
    @NotNull
    public static final QueryDef<LoadKey, GraphNodes> GRAPH_NODES =
            QueryDef.of("xini.script.graphNodes", GraphNodes::build);
    /**
     * What the bodies of one slice of those scripts name, so that no execution records a dependency per script of a
     * large load.
     */
    @NotNull
    public static final QueryDef<EffectNodes.SliceKey, GraphNodes.Slice> GRAPH_SLICE =
            QueryDef.of("xini.script.graphSlice", GraphNodes::slice);
    /**
     * The functions and checks of the load that the override rules refuse; reports {@code XINI2510} and the
     * override codes that involve a function or a check.
     */
    @NotNull
    public static final QueryDef<LoadKey, OverrideKinds.Refusals> OVERRIDE_KINDS =
            QueryDef.of("xini.script.overrideKinds", OverrideKinds::check);
    /**
     * Whether every {@code mut fn} of the load may write what it writes; reports {@code XINI2610}. Only this query
     * and the bindings read the grants of the host, so a changed grant checks no body again.
     */
    @NotNull
    public static final QueryDef<LoadKey, Boolean> WRITE_GRANTS =
            QueryDef.of("xini.script.writeGrants", WriteGrants::check);

    /**
     * Prevents construction of the query container.
     */
    private KeyQueries() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects the functions and checks of one file.
     *
     * @param context active query context
     * @param key file key
     * @return the items; empty for a file without sections
     */
    @NotNull
    private static SectionItems sectionItems(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, key);
        return SectionItems.collect(context.get(XiniModelQueries.DOCUMENT, key).syntax().root(), entries,
                context.get(XiniModelQueries.ACTIVE_ITEMS, key), context.cancellation());
    }
}
