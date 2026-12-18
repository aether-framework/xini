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

package de.splatgames.aether.xini.examples.syntax;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import de.splatgames.aether.xini.syntax.view.script.body.StructuredBodyView;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Demonstrates the script-expression views exposed by the syntax layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptViewExamples {

    /**
     * Prevents construction of the examples namespace.
     */
    private ScriptViewExamples() {
    }

    /**
     * Checks whether the ordinary public parse exposes a structured computed body.
     *
     * @return {@code opaque} while the public parser retains script bodies as tokens
     */
    @NotNull
    public static String structuredBody() {
        // @formatter:off
        // @start region="structuredBody"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("app.xini", "port: int = ${ self.base + 1 }\n")));
        final FileView file = new FileView(parse.tree().root());
        final ComputedValueView value = (ComputedValueView) file.rootSection().entries().getFirst().value();
        final StructuredBodyView structured = StructuredBodyView.find(value.body());
        return structured == null ? "opaque" : structured.tail().toString();
        // @end
        // @formatter:on
    }

    /**
     * Reads a function declaration from a structured script item block.
     *
     * @return the declared function name {@code double}
     */
    @NotNull
    public static String structuredItems() {
        // @formatter:off
        // @start region="structuredItems"
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "app.xini", "script {\n  fn double(x: int) -> int = x * 2;\n}\n"));
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        final XiniParse parse = XiniLanguage.xini(options).parse(unit);
        final FileView file = new FileView(parse.tree().root());
        final ScriptBlockView block = file.rootSection().scriptBlocks().getFirst();
        final ItemBlockBodyView body = Objects.requireNonNull(ItemBlockBodyView.find(block), "body");
        final FnDeclView function = (FnDeclView) body.items().getFirst();
        return Objects.requireNonNull(function.nameToken(), "nameToken").text();
        // @end
        // @formatter:on
    }
}
