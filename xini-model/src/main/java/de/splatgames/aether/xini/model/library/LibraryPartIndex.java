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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Lists the library texts with their identities. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryPartIndex {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibraryPartIndex() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns every part, module by module.
     *
     * @return the parts in the order of {@link LibraryTexts#parts()}
     */
    @NotNull
    static @Unmodifiable List<LibraryPart> parts() {
        // @formatter:off
        return List.of(
                part("checks", "xini:checks/module", ChecksTexts.moduleText()),
                part("checks", "xini:checks/rules", ChecksTexts.rulesText()),
                part("clock", "xini:clock/module", ClockTexts.moduleText()),
                part("clock", "xini:clock/time", ClockTexts.timeText()),
                part("env", "xini:env/module", EnvTexts.moduleText()),
                part("env", "xini:env/variables", EnvTexts.variablesText()),
                part("prelude", "xini:prelude/module", PreludeTexts.moduleText()),
                part("prelude", "xini:prelude/collections/list", PreludeCollectionsTexts.listText()),
                part("prelude", "xini:prelude/collections/map", PreludeCollectionsTexts.mapText()),
                part("prelude", "xini:prelude/config/section", PreludeConfigTexts.sectionText()),
                part("prelude", "xini:prelude/config/value", PreludeConfigTexts.valueText()),
                part("prelude", "xini:prelude/core/any", PreludeCoreTexts.anyText()),
                part("prelude", "xini:prelude/core/assertions", PreludeCoreTexts.assertionsText()),
                part("prelude", "xini:prelude/core/boolean", PreludeCoreTexts.booleanText()),
                part("prelude", "xini:prelude/core/comparison", PreludeCoreTexts.comparisonText()),
                part("prelude", "xini:prelude/core/display", PreludeCoreTexts.displayText()),
                part("prelude", "xini:prelude/core/never", PreludeCoreTexts.neverText()),
                part("prelude", "xini:prelude/numeric/big", PreludeNumericTexts.bigText()),
                part("prelude", "xini:prelude/numeric/conversion", PreludeNumericTexts.conversionText()),
                part("prelude", "xini:prelude/numeric/float", PreludeNumericTexts.floatText()),
                part("prelude", "xini:prelude/numeric/integer", PreludeNumericTexts.integerText()),
                part("prelude", "xini:prelude/outcome/option", PreludeOutcomeTexts.optionText()),
                part("prelude", "xini:prelude/outcome/result", PreludeOutcomeTexts.resultText()),
                part("prelude", "xini:prelude/quantity/duration", PreludeQuantityTexts.durationText()),
                part("prelude", "xini:prelude/quantity/quantity", PreludeQuantityTexts.quantityText()),
                part("prelude", "xini:prelude/quantity/size", PreludeQuantityTexts.sizeText()),
                part("prelude", "xini:prelude/temporal/date", PreludeTemporalTexts.dateText()),
                part("prelude", "xini:prelude/temporal/datetime", PreludeTemporalTexts.datetimeText()),
                part("prelude", "xini:prelude/temporal/offsetdatetime", PreludeTemporalTexts.offsetdatetimeText()),
                part("prelude", "xini:prelude/temporal/period", PreludeTemporalTexts.periodText()),
                part("prelude", "xini:prelude/temporal/time", PreludeTemporalTexts.timeText()),
                part("prelude", "xini:prelude/text/char", PreludeTextTexts.charText()),
                part("prelude", "xini:prelude/text/path", PreludeTextTexts.pathText()),
                part("prelude", "xini:prelude/text/string", PreludeTextTexts.stringText()),
                part("prelude", "xini:prelude/text/uri", PreludeTextTexts.uriText()),
                part("random", "xini:random/module", RandomTexts.moduleText()),
                part("random", "xini:random/numbers", RandomTexts.numbersText()),
                part("units", "xini:units/module", UnitsTexts.moduleText()),
                part("units", "xini:units/length", UnitsTexts.lengthText()),
                part("units", "xini:units/mass", UnitsTexts.massText()),
                part("units", "xini:units/rate", UnitsTexts.rateText()),
                part("units", "xini:units/ratio", UnitsTexts.ratioText()));
        // @formatter:on
    }

    /**
     * Creates one part.
     *
     * @param module id of the module
     * @param identity identity of the part
     * @param text text of the part
     * @return the part
     */
    @NotNull
    private static LibraryPart part(@NotNull final String module,
                                    @NotNull final String identity,
                                    @NotNull final String text) {
        return new LibraryPart(ResourceId.parse(identity), module, text);
    }
}
