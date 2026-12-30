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


package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the variants that the written values of keys name, such as {@code High} in {@code level: Level = High}.
 *
 * <p>Such a value is no script: the model reads the bare text as a variant of the key's enum. Only the value as a whole
 * can name one, because a list or a map takes no bare text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EnumValueSites {

    /**
     * Forbids instances.
     */
    private EnumValueSites() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects the variant names among the values of a file.
     *
     * @param load the load of the provider call; loaded
     * @param file a file the load read
     * @param document the parsed file
     * @param entries the model's entries of the file
     * @param place the part of the file; sites beside it may be missing
     * @return one site for each value that names a variant of the key's enum, in the order of the declarations
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Site.VariantName> of(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                     @NotNull final XiniDocument document, @NotNull final FileEntries entries,
                                     @NotNull final SitePlace place) {
        final List<Site.VariantName> found = new ArrayList<>();
        TypeTable table = null;
        for (final Declaration declaration : entries.declarations()) {
            load.cancellation().checkCancelled();
            final Span span = declaration.valueSpan();
            // only a bare word of a key with a named type can be a variant; the text is compared to leave out quotes
            if (span == null || !declaration.resource().equals(file) || !place.covers(span)
                    || !(declaration.value() instanceof final XiniValue.Text text)
                    || !span.unit().equals(document.unit().id()) || span.end() > document.text().length()
                    || !document.text().substring(span.start(), span.end()).equals(text.value())) {
                continue;
            }
            final XiniType declared = QuantitySites.declaredType(load, declaration).type();
            if (declared == null || declared.kind() != XiniValueKind.TYPED) {
                continue;
            }
            CheckType type = load.evaluator().get(XiniScriptQueries.KEY_FACTS,
                    new KeyDefinition(new FileKey(load.key(), file), declaration.path())).type();
            while (type.form() == CheckType.Form.OPTIONAL) {
                type = type.arguments().getFirst();
            }
            final XiniSymbol.Item item = type.declaration();
            if (item == null) {
                continue;
            }
            if (table == null) {
                table = load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key());
            }
            final TypeTable.EnumType choices = table.enumType(item);
            final String name = ScriptIdentifiers.normalize(text.value());
            if (choices != null && choices.variants().stream().anyMatch(variant -> variant.name().equals(name))) {
                found.add(new Site.VariantName(item, name, false, span, file));
            }
        }
        return found;
    }
}
