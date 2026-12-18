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
package de.splatgames.aether.xini.examples.model.modifier;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

/**
 * Supplies compiled regions embedded in the modifier API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModifierExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private ModifierExamples() {
    }

    /**
     * Demonstrates the stable source spelling and semantic class of a modifier.
     *
     * @return whether the observations have their expected values
     */
    public static boolean modifierKeyword() {
        // @formatter:off
        // @start region="modifierKeyword"
        final String keyword = XiniModifier.READ_ONLY.keyword();
        return keyword.equals("read-only") && XiniModifier.READ_ONLY.isProtective();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates receiver-precedence union of inherited and written modifiers.
     *
     * @param header source site of an inherited modifier
     * @param entry source site of a written modifier
     * @return effective modifiers in enum order
     */
    @NotNull
    public static Set<XiniModifier> modifierSetUnion(@NotNull final Span header, @NotNull final Span entry) {
        // @formatter:off
        // @start region="modifierSetUnion"
        final ModifierSet inherited = ModifierSet.empty().with(XiniModifier.SECRET, header);
        final ModifierSet written = ModifierSet.empty().with(XiniModifier.READ_ONLY, entry);
        final ModifierSet effective = written.union(inherited);
        return effective.asSet();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates retained source sites.
     *
     * @param site source site to retain
     * @return whether the exact site is returned
     */
    public static boolean modifierSetSites(@NotNull final Span site) {
        // @formatter:off
        // @start region="modifierSetSites"
        final ModifierSet modifiers = ModifierSet.empty().with(XiniModifier.SECRET, site);
        return modifiers.site(XiniModifier.SECRET).equals(site);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates module and file open-target categories.
     *
     * @return whether each factory produced its requested category
     */
    public static boolean openTargetKinds() {
        // @formatter:off
        // @start region="openTargetKinds"
        final OpenTarget module = OpenTarget.module("app.prod", Span.of(SourceId.of(0), 0, 1));
        final OpenTarget file = OpenTarget.file("base.xini", Span.of(SourceId.of(0), 9, 10));
        return module.isModule() && file.isFile();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates that an untyped secret-value view is masked.
     *
     * @return whether the visible text is the standard secret mask
     */
    public static boolean secretEntryIsMasked() {
        // @formatter:off
        // @start region="secretEntryIsMasked"
        final XiniValue secret = XiniValue.secret(XiniValue.of("value"));
        return secret.text().equals(XiniValue.MASK);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates bundled modifier diagnostic explanation lookup.
     *
     * @return whether the expected heading starts the explanation
     */
    public static boolean explainModifierCode() {
        // @formatter:off
        // @start region="explainModifierCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniModifierCodes.OPEN_AND_FINAL);
        return explanation.startsWith("# XINI1303");
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates bundled override diagnostic explanation lookup.
     *
     * @return whether the expected heading starts the explanation
     */
    public static boolean explainOverrideCode() {
        // @formatter:off
        // @start region="explainOverrideCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniOverrideCodes.NOT_OPEN);
        return explanation.startsWith("# XINI1600");
        // @end
        // @formatter:on
    }
}
