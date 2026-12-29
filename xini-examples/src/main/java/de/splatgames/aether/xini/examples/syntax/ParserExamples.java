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
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Demonstrates level detection, lossless parsing and typed tree views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ParserExamples {

    /**
     * Prevents construction of the examples namespace.
     */
    private ParserExamples() {
    }

    /**
     * Parses one INI-level file and summarizes its lossless root.
     *
     * @return {@code FILE false}
     */
    @NotNull
    public static String parseIni() {
        // @formatter:off
        // @start region="parseIni"
        final XiniParse parse = XiniLanguage.ini().parse(
                SourceUnit.standalone(SourceText.of("app.ini", "[server]\nport = \"8080\"\n")));
        return parse.tree().root().kind().name() + " " + parse.hasErrors();
        // @end
        // @formatter:on
    }

    /**
     * Classifies an open-ended parse for an incremental caller.
     *
     * @return {@code continue}
     */
    @NotNull
    public static String parseStatus() {
        // @formatter:off
        // @start region="parseStatus"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("fragment.xini", "items = [1,\n")));
        return switch (parse.status()) {
            case COMPLETE -> "ready";
            case EMPTY -> "empty";
            case INCOMPLETE -> "continue";
            case INVALID -> "reject";
            default -> "unknown";
        };
        // @end
        // @formatter:on
    }

    /**
     * Parses one XINI-level file and summarizes its lossless root.
     *
     * @return {@code FILE false}
     */
    @NotNull
    public static String parseXini() {
        // @formatter:off
        // @start region="parseXini"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("app.xini", "secret [db]\nread-only port: int = 5432 ; default\n")));
        return parse.tree().root().kind().name() + " " + parse.hasErrors();
        // @end
        // @formatter:on
    }

    /**
     * Reads one section entry through total typed views.
     *
     * @return {@code server.port=8080}
     */
    @NotNull
    public static String readEntries() {
        // @formatter:off
        // @start region="readEntries"
        final XiniParse parse = XiniLanguage.ini().parse(
                SourceUnit.standalone(SourceText.of("app.ini", "[server]\nport = \"8080\"\n")));
        final FileView file = new FileView(parse.tree().root());
        final SectionView server = file.sections().get(0);
        final EntryView port = server.entries().get(0);
        final PlainValueView value = (PlainValueView) port.value();
        return server.name() + "." + port.key() + "=" + value.unquotedText();
        // @end
        // @formatter:on
    }

    /**
     * Reads modifiers, paths and a type through XINI-level views.
     *
     * @return {@code secret db.port: int}
     */
    @NotNull
    public static String readTypedEntry() {
        // @formatter:off
        // @start region="readTypedEntry"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("app.xini", "secret [db]\nread-only port: int = 5432 ; default\n")));
        final SectionView db = new FileView(parse.tree().root()).sections().get(0);
        final EntryView port = db.entries().get(0);
        return db.modifiers().get(0).name() + " " + db.path().segments().get(0).text() + "."
                + port.keyPath().segments().get(0).text() + ": " + port.type().type().name();
        // @end
        // @formatter:on
    }

    /**
     * Reads the joined text and line structure of a continued configparser value.
     *
     * @return {@code packages=|a|b 2}
     */
    @NotNull
    public static String readContinuedValue() {
        // @formatter:off
        // @start region="readContinuedValue"
        final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER))
                .parse(SourceUnit.standalone(SourceText.of("setup.cfg", "[options]\npackages =\n    a\n    b\n")));
        final EntryView entry = new FileView(parse.tree().root()).sections().get(0).entries().get(0);
        final PlainValueView value = (PlainValueView) entry.value();
        return entry.key() + "=" + value.rawText().replace("\n", "|") + " " + value.continuationLines().size();
        // @end
        // @formatter:on
    }

    /**
     * Reads quoted paths from the leading directive header.
     *
     * @return {@code 'base.xini' 'local.ini'}
     */
    @NotNull
    public static String readHeader() {
        // @formatter:off
        // @start region="readHeader"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("app.xini", "#xini 1\n#include 'base.xini'\n#include? 'local.ini'\n[server]\n")));
        final HeaderView header = new FileView(parse.tree().root()).header();
        final List<String> paths = new ArrayList<>();
        if (header != null) {
            for (final DirectiveView directive : header.directives()) {
                if (directive instanceof IncludeDirectiveView include && include.path() != null) {
                    paths.add(include.path().text());
                }
            }
        }
        return String.join(" ", paths);   // 'base.xini' 'local.ini'
        // @end
        // @formatter:on
    }

    /**
     * Reads direct entries from every branch of a conditional group.
     *
     * @return {@code IF:workers ELSE:workers}
     */
    @NotNull
    public static String readConditionalGroup() {
        // @formatter:off
        // @start region="readConditionalGroup"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("app.xini",
                "[server]\n#if PROFILE == \"prod\"\nworkers = 32\n#else\nworkers = 2\n#endif\n")));
        final SectionView server = new FileView(parse.tree().root()).sections().getFirst();
        final ConditionalGroupView group = server.conditionalGroups().getFirst();
        final List<String> keys = new ArrayList<>();
        for (final ConditionalBranchView branch : group.branches()) {
            for (final EntryView entry : branch.entries()) {
                keys.add(branch.branchKind() + ":" + entry.keyPath().segments().getFirst().text());
            }
        }
        return String.join(" ", keys);   // IF:workers ELSE:workers
        // @end
        // @formatter:on
    }

    /**
     * Reads a computed value and function through opaque script-form views.
     *
     * @return {@code 1 + 2 area}
     */
    @NotNull
    public static String scriptForms() {
        // @formatter:off
        // @start region="scriptForms"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("app.xini", "x = ${ 1 + 2 }\nfn area() = 1\n")));
        final SectionView root = new FileView(parse.tree().root()).rootSection();
        final ComputedValueView computed = (ComputedValueView) root.entries().get(0).value();
        final FunctionItemView area = root.functions().get(0);
        return computed.body().sourceText() + " " + area.name();
        // @end
        // @formatter:on
    }

    /**
     * Reads a public unit declaration and one of its unit entries.
     *
     * @return {@code Ticks true sec=20t}
     */
    @NotNull
    public static String readUnitDeclaration() {
        // @formatter:off
        // @start region="readUnitDeclaration"
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
                SourceText.of("app.xini", "pub unit Ticks: long { t = 1, sec = 20t }\n[game]\n")));
        final UnitDeclarationView unit = new FileView(parse.tree().root()).rootSection().unitDeclarations().get(0);
        final UnitEntryView second = unit.entries().get(1);
        return unit.name() + " " + unit.isPublic() + " " + second.name() + "=" + second.factor(); // Ticks true sec=20t
        // @end
        // @formatter:on
    }

    /**
     * Resolves a marker ahead of an INI file-name extension.
     *
     * @return {@code XINI MARKER}
     */
    @NotNull
    public static String detectLevel() {
        // @formatter:off
        // @start region="detectLevel"
        final SourceText text = SourceText.of("settings.ini", "#xini 1\n[server]\n");
        final LevelDetection detection = XiniLanguage.detectLevel(text, null, "settings.ini");
        return detection.level() + " " + detection.reason();
        // @end
        // @formatter:on
    }
}
