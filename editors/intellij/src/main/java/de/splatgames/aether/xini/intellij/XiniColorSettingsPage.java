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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.PlainSyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.options.colors.AttributesDescriptor;
import com.intellij.openapi.options.colors.ColorDescriptor;
import com.intellij.openapi.options.colors.ColorSettingsPage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import javax.swing.Icon;
import java.util.Map;

/**
 * Lists XINI's colour-scheme entries under <b>Settings | Editor | Color Scheme | XINI</b>, with a preview.
 *
 * <p>In an editor the lexer colours what the kind of a token decides and the language server the names. The preview has
 * no server, so it is marked up completely: every coloured span of the demo file is wrapped in a tag that names its
 * entry, and the plain highlighter leaves the rest as text. Each entry starts with the colour of its Java counterpart,
 * as {@link XiniColors} declares, so a user only changes what should differ from Java.
 *
 * <p>The page holds no state and is safe to use from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniColors
 */
public final class XiniColorSettingsPage implements ColorSettingsPage {

    /**
     * Entries in the order the page lists them, grouped with {@code //}.
     */
    @NotNull
    private static final AttributesDescriptor[] DESCRIPTORS = {
            new AttributesDescriptor("Structure//Section", XiniColors.SECTION),
            new AttributesDescriptor("Structure//Key", XiniColors.KEY),
            new AttributesDescriptor("Structure//Directive", XiniColors.DIRECTIVE),
            new AttributesDescriptor("Structure//Attribute (@deprecated)", XiniColors.DECORATOR),
            new AttributesDescriptor("Keywords//Modifier", XiniColors.MODIFIER),
            new AttributesDescriptor("Keywords//Keyword", XiniColors.KEYWORD),
            new AttributesDescriptor("Values//String and bare value", XiniColors.STRING),
            new AttributesDescriptor("Values//Number", XiniColors.NUMBER),
            new AttributesDescriptor("Values//Unit", XiniColors.UNIT),
            new AttributesDescriptor("Comment", XiniColors.COMMENT),
            new AttributesDescriptor("Documentation comment", XiniColors.DOC_COMMENT),
            new AttributesDescriptor("Documentation comment reference ([name], @see)", XiniColors.DOC_REFERENCE),
            new AttributesDescriptor("Operator", XiniColors.OPERATOR),
            new AttributesDescriptor("Script//Function declaration", XiniColors.FUNCTION_DECLARATION),
            new AttributesDescriptor("Script//Function call", XiniColors.FUNCTION_CALL),
            new AttributesDescriptor("Script//Method call", XiniColors.METHOD_CALL),
            new AttributesDescriptor("Script//Constant", XiniColors.CONSTANT),
            new AttributesDescriptor("Script//Parameter", XiniColors.PARAMETER),
            new AttributesDescriptor("Script//Local variable", XiniColors.LOCAL_VARIABLE),
            new AttributesDescriptor("Script//Wildcard (_)", XiniColors.WILDCARD),
            new AttributesDescriptor("Script//Field", XiniColors.FIELD),
            new AttributesDescriptor("Script//Module path", XiniColors.MODULE),
            new AttributesDescriptor("Script//Built-in type", XiniColors.BUILTIN_TYPE),
            new AttributesDescriptor("Script//Quantity type and type alias", XiniColors.TYPE),
            new AttributesDescriptor("Script//Type parameter", XiniColors.TYPE_PARAMETER),
            new AttributesDescriptor("Script//Struct", XiniColors.STRUCT),
            new AttributesDescriptor("Script//Enum", XiniColors.ENUM),
            new AttributesDescriptor("Script//Enum variant", XiniColors.ENUM_MEMBER),
    };

    /**
     * Tags of the demo text and the entry each one shows.
     */
    @NotNull
    private static final @Unmodifiable Map<String, TextAttributesKey> TAGS = Map.ofEntries(
            Map.entry("section", XiniColors.SECTION),
            Map.entry("key", XiniColors.KEY),
            Map.entry("directive", XiniColors.DIRECTIVE),
            Map.entry("decorator", XiniColors.DECORATOR),
            Map.entry("modifier", XiniColors.MODIFIER),
            Map.entry("keyword", XiniColors.KEYWORD),
            Map.entry("string", XiniColors.STRING),
            Map.entry("number", XiniColors.NUMBER),
            Map.entry("unit", XiniColors.UNIT),
            Map.entry("comment", XiniColors.COMMENT),
            Map.entry("docComment", XiniColors.DOC_COMMENT),
            Map.entry("docReference", XiniColors.DOC_REFERENCE),
            Map.entry("operator", XiniColors.OPERATOR),
            Map.entry("functionDeclaration", XiniColors.FUNCTION_DECLARATION),
            Map.entry("functionCall", XiniColors.FUNCTION_CALL),
            Map.entry("methodCall", XiniColors.METHOD_CALL),
            Map.entry("wildcard", XiniColors.WILDCARD),
            Map.entry("field", XiniColors.FIELD),
            Map.entry("module", XiniColors.MODULE),
            Map.entry("constant", XiniColors.CONSTANT),
            Map.entry("parameter", XiniColors.PARAMETER),
            Map.entry("localVariable", XiniColors.LOCAL_VARIABLE),
            Map.entry("builtinType", XiniColors.BUILTIN_TYPE),
            Map.entry("type", XiniColors.TYPE),
            Map.entry("typeParameter", XiniColors.TYPE_PARAMETER),
            Map.entry("struct", XiniColors.STRUCT),
            Map.entry("enum", XiniColors.ENUM),
            Map.entry("enumMember", XiniColors.ENUM_MEMBER));

    /**
     * Demo file: the configuration of a small game server, marked up with the tags of {@link #TAGS}.
     */
    @NotNull
    private static final String DEMO = """
            <comment>; Settings of a small game server.</comment>
            <directive>#xini</directive> 1.1
            <directive>#scripts</directive> allow
            <directive>#include</directive> <string>'base.xini'</string>

            <keyword>unit</keyword> <type>Ticks</type><operator>:</operator> <builtinType>long</builtinType> { \
            <unit>t</unit> <operator>=</operator> <string>1</string>, <unit>sec</unit> <operator>=</operator> \
            <number>20</number><unit>t</unit>, <unit>minute</unit> <operator>=</operator> <number>60</number><unit>sec</unit> }

            <keyword>script</keyword> {
                <keyword>use</keyword> <module>base</module><operator>::</operator><type>Ticks</type>;
                <keyword>const</keyword> <constant>FIRST_FREE_PORT</constant><operator>:</operator> \
            <builtinType>int</builtinType> <operator>=</operator> <number>1024</number>;
                <keyword>enum</keyword> <enum>Mode</enum> { <enumMember>Survival</enumMember>, \
            <enumMember>Creative</enumMember> }
                <keyword>struct</keyword> <struct>Slot</struct> { <field>size</field><operator>:</operator> \
            <builtinType>int</builtinType>, <field>mode</field><operator>:</operator> <enum>Mode</enum> }
                <keyword>fn</keyword> <functionDeclaration>first</functionDeclaration>\
            <operator><</operator><typeParameter>T</typeParameter><operator>></operator>(<parameter>items</parameter>\
            <operator>:</operator> <builtinType>List</builtinType><operator><</operator><typeParameter>T</typeParameter>\
            <operator>></operator>) <operator>-></operator> <typeParameter>T</typeParameter>;

                <docComment>/// Returns half the [</docComment><docReference>cores</docReference><docComment>].</docComment>
                <docComment>/// @see </docComment><docReference>label</docReference>
                <decorator>@allow</decorator>(<string>"unused"</string>)
                <keyword>fn</keyword> <functionDeclaration>half</functionDeclaration>(<parameter>cores</parameter>\
            <operator>:</operator> <builtinType>int</builtinType>) <operator>-></operator> <builtinType>int</builtinType> {
                    <keyword>let</keyword> <localVariable>result</localVariable> <operator>=</operator> \
            <parameter>cores</parameter> <operator>/</operator> <number>2</number>;
                    <localVariable>result</localVariable>
                }

                <keyword>fn</keyword> <functionDeclaration>label</functionDeclaration>(<parameter>mode</parameter>\
            <operator>:</operator> <enum>Mode</enum>) <operator>-></operator> <builtinType>string</builtinType> \
            <operator>=</operator> <keyword>match</keyword> <parameter>mode</parameter> {
                    <enum>Mode</enum><operator>::</operator><enumMember>Survival</enumMember> <operator>=></operator> \
            <string>"survival"</string>,
                    <enum>Mode</enum><operator>::</operator><enumMember>Creative</enumMember> <operator>=></operator> \
            <string>"creative"</string>,
                    <wildcard>_</wildcard> <operator>=></operator> <string>"other"</string>
                };
            }

            [<section>server</section>]
            <key>host</key> <operator>=</operator> <string>play.example.org</string>
            <modifier>final</modifier> <key>port</key><operator>:</operator> <builtinType>u16</builtinType> \
            <operator>=</operator> <string>25565</string>
            <modifier>secret</modifier> <key>rcon_password</key><operator>:</operator> <builtinType>string</builtinType> \
            <operator>=</operator> <string>'qZ7vK9mR2pL4'</string>
            <key>threads</key><operator>:</operator> <builtinType>int</builtinType> <operator>=</operator> \
            ${ <functionCall>half</functionCall>(<number>16</number>) }

            <keyword>check</keyword> <functionDeclaration>unprivileged_port</functionDeclaration> \
            <operator>=</operator> <keyword>self</keyword>.<key>port</key> \
            <operator>>=</operator> <constant>FIRST_FREE_PORT</constant>

            [<section>world</section>]
            <key>autosave</key><operator>:</operator> <type>Ticks</type> <operator>=</operator> \
            <number>5</number><unit>minute</unit>
            <key>respawn</key><operator>:</operator> <module>base</module><operator>::</operator><type>Ticks</type> \
            <operator>=</operator> <number>2</number><unit>sec</unit>
            <key>keepalive</key><operator>:</operator> <builtinType>duration</builtinType> <operator>=</operator> \
            <number>15</number><unit>s</unit>
            <key>workers</key><operator>:</operator> <builtinType>int</builtinType> <operator>=</operator> \
            ${ <section>server</section>.<key>threads</key> <operator>*</operator> <number>2</number> }
            <key>mode</key><operator>:</operator> <builtinType>string</builtinType> <operator>=</operator> \
            ${ <functionCall>label</functionCall>(<enum>Mode</enum><operator>::</operator>\
            <enumMember>Survival</enumMember>) }
            <key>banner</key><operator>:</operator> <builtinType>string</builtinType> <operator>=</operator> \
            ${ <key>mode</key>.<methodCall>to_upper</methodCall>() }
            """;

    /**
     * Creates the page; the platform instantiates it from {@code plugin.xml}.
     */
    public XiniColorSettingsPage() {
    }

    /**
     * Returns the XINI file icon, shown beside the page name.
     *
     * @return the file icon
     */
    @Override
    @NotNull
    public Icon getIcon() {
        return XiniFileType.INSTANCE.getIcon();
    }

    /**
     * Returns a highlighter that colours nothing, since every coloured span of the preview is tagged.
     *
     * @return a plain-text highlighter
     */
    @Override
    @NotNull
    public SyntaxHighlighter getHighlighter() {
        return new PlainSyntaxHighlighter();
    }

    /**
     * Returns the marked-up demo file.
     *
     * @return the demo text with one tag per coloured span
     */
    @Override
    @NotNull
    public String getDemoText() {
        return DEMO;
    }

    /**
     * Returns the tags of the demo text and the entries they show.
     *
     * @return an unmodifiable map from tag name to entry
     */
    @Override
    @NotNull
    public @Unmodifiable Map<String, TextAttributesKey> getAdditionalHighlightingTagToDescriptorMap() {
        return TAGS;
    }

    /**
     * Returns the entries the page lets the user change.
     *
     * @return a new array of the descriptors, one per XINI entry
     */
    @Override
    @NotNull
    public AttributesDescriptor[] getAttributeDescriptors() {
        return DESCRIPTORS.clone();
    }

    /**
     * Returns no plain colour entries; XINI has text attributes only.
     *
     * @return an empty array
     */
    @Override
    @NotNull
    public ColorDescriptor[] getColorDescriptors() {
        return ColorDescriptor.EMPTY_ARRAY;
    }

    /**
     * Returns the name the page carries in the settings tree.
     *
     * @return {@code XINI}
     */
    @Override
    @NotNull
    public String getDisplayName() {
        return XiniIdentity.DISPLAY_NAME;
    }
}
