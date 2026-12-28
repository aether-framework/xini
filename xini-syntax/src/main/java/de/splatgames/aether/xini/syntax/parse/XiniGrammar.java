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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.xini.syntax.internal.LanguageVersion;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lifecycle.FeatureTable;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.function.Function;

/**
 * Parses a complete token stream according to the INI or XINI configuration grammar.
 *
 * <p>{@link #ini(XiniProfile)} applies one INI loader profile. {@link #xini()} parses modifiers, hierarchical paths,
 * type annotations and structured values independently of the loader profile retained by higher-level options. It
 * groups recognized directives before the first content token in a {@link XiniKind#HEADER} and retains later
 * directives in their containing section. Every parse receives a fresh grammar bound to its parser and is confined to
 * that parser's thread.
 *
 * <p>Malformed input is represented by error nodes and diagnostics. The driver owns the file root and handles frontend
 * limit aborts, while recursive type and collection rules use the parser's nesting scopes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniGrammar extends ParserBase<XiniKind> {

    /**
     * Shared stateless factory for XINI-level grammar instances.
     */
    @NotNull
    private static final Function<Parser, XiniGrammar> XINI = XiniGrammar::createXini;

    /**
     * INI item rules when the grammar represents an INI loader profile.
     */
    @Nullable
    private final IniItemRules iniItems;

    /**
     * XINI item rules when the grammar represents the extended language level.
     */
    @Nullable
    private final ItemRules xiniItems;

    /**
     * Creates one thread-confined grammar over a parser.
     *
     * @param parser parser to drive
     * @param profile INI loader profile, or {@code null} for XINI level
     */
    private XiniGrammar(@NotNull final Parser parser, @Nullable final XiniProfile profile) {
        this(parser, profile, 64, 64, ItemRules.SCRIPTS_OPAQUE, 0);
    }

    /**
     * Creates one grammar with explicit conditional-group and condition-expression limits.
     *
     * @param parser parser to drive
     * @param profile INI loader profile, or {@code null} for XINI level
     * @param conditional maximum number of open conditional groups
     * @param condition maximum parenthesis and prefix nesting in a condition
     * @param scriptMode package script-mode constant
     * @param minor minor language version whose additions the grammar accepts
     * @throws NullPointerException if {@code parser} is {@code null}
     */
    private XiniGrammar(@NotNull final Parser parser, @Nullable final XiniProfile profile, final int conditional,
                        final int condition, final int scriptMode, final int minor) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.iniItems = profile == null ? null : new IniItemRules(parser, profile);
        this.xiniItems = profile == null
                ? new ItemRules(parser, conditional, condition, scriptMode, minor, FeatureTable.shipped()) : null;
    }

    /**
     * Creates a XINI grammar that checks {@code #feature} lines against a given table.
     *
     * @param features table the lines are checked against
     * @param parser parser to drive
     * @throws NullPointerException if an argument is {@code null}
     */
    private XiniGrammar(@NotNull final FeatureTable features, @NotNull final Parser parser) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.iniItems = null;
        this.xiniItems = new ItemRules(parser, 64, 64, ItemRules.SCRIPTS_OPAQUE, 0, features);
    }

    /**
     * Returns a XINI grammar factory that checks {@code #feature} lines against a given table instead of the shipped
     * one, so a test can reach the checks that the shipped table, which is empty, never reaches.
     *
     * @param features table the lines are checked against
     * @return a factory that creates one grammar per parser
     * @throws NullPointerException if {@code features} is {@code null}
     */
    @NotNull
    static Function<Parser, XiniGrammar> xiniChecking(@NotNull final FeatureTable features) {
        Objects.requireNonNull(features, "features");
        return parser -> new XiniGrammar(features, parser);
    }

    /**
     * Creates one XINI-level grammar for the shared method-reference factory.
     *
     * @param parser parser to drive
     * @return a fresh grammar bound to {@code parser}
     */
    @NotNull
    private static XiniGrammar createXini(@NotNull final Parser parser) {
        return new XiniGrammar(parser, null);
    }

    /**
     * Returns a grammar factory for INI-level files under one loader profile.
     *
     * @param profile profile that determines delimiter and key-without-value rules
     * @return an immutable factory that creates one grammar per parser
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> ini(@NotNull final XiniProfile profile) {
        final XiniProfile checked = Objects.requireNonNull(profile, "profile");
        return parser -> new XiniGrammar(parser, checked);
    }

    /**
     * Returns the shared grammar factory for XINI-level files.
     *
     * @return an immutable factory that creates one grammar per parser
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xini() {
        return XINI;
    }

    /**
     * Returns a XINI-level grammar factory with explicit conditional limits.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if either limit lies outside 1 through 512
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xini(@Range(from = 1, to = 512) final int maxConditionalNesting,
                                                     @Range(from = 1, to = 512) final int maxConditionNesting) {
        return xini(maxConditionalNesting, maxConditionNesting, 0);
    }

    /**
     * Returns a XINI-level grammar factory with explicit conditional limits for one minor language version.
     *
     * <p>Minor version {@code 1} accepts {@code #elifdef} and {@code #elifndef} as branches and reports {@code priv},
     * {@code crate} and {@code static} in scripts with guidance; minor version {@code 0} reports all five as reserved.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @param minor minor language version, {@code 0} or {@code 1}
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if a limit lies outside 1 through 512 or the version is unknown
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xini(@Range(from = 1, to = 512) final int maxConditionalNesting,
                                                     @Range(from = 1, to = 512) final int maxConditionNesting,
                                                     @Range(from = 0, to = LanguageVersion.MINOR) final int minor) {
        checkLimits(maxConditionalNesting, maxConditionNesting);
        checkMinor(minor);
        return parser -> new XiniGrammar(parser, null, maxConditionalNesting, maxConditionNesting,
                ItemRules.SCRIPTS_OPAQUE, minor);
    }

    /**
     * Returns a XINI grammar factory that structures every script body.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if either limit lies outside 1 through 512
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xiniStructured(
            @Range(from = 1, to = 512) final int maxConditionalNesting,
            @Range(from = 1, to = 512) final int maxConditionNesting) {
        return xiniStructured(maxConditionalNesting, maxConditionNesting, 0);
    }

    /**
     * Returns a XINI grammar factory that structures every script body, for one minor language version.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @param minor minor language version, {@code 0} or {@code 1}, as in {@link #xini(int, int, int)}
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if a limit lies outside 1 through 512 or the version is unknown
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xiniStructured(
            @Range(from = 1, to = 512) final int maxConditionalNesting,
            @Range(from = 1, to = 512) final int maxConditionNesting,
            @Range(from = 0, to = LanguageVersion.MINOR) final int minor) {
        checkLimits(maxConditionalNesting, maxConditionNesting);
        checkMinor(minor);
        return parser -> new XiniGrammar(parser, null, maxConditionalNesting, maxConditionNesting,
                ItemRules.SCRIPTS_STRUCTURED, minor);
    }

    /**
     * Returns a XINI grammar factory that follows a direct {@code #scripts allow} header request.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if either limit lies outside 1 through 512
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xiniWhenHeaderAllows(
            @Range(from = 1, to = 512) final int maxConditionalNesting,
            @Range(from = 1, to = 512) final int maxConditionNesting) {
        return xiniWhenHeaderAllows(maxConditionalNesting, maxConditionNesting, 0);
    }

    /**
     * Returns a XINI grammar factory that follows a direct {@code #scripts allow} header request, for one minor
     * language version.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @param minor minor language version, {@code 0} or {@code 1}, as in {@link #xini(int, int, int)}
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if a limit lies outside 1 through 512 or the version is unknown
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xiniWhenHeaderAllows(
            @Range(from = 1, to = 512) final int maxConditionalNesting,
            @Range(from = 1, to = 512) final int maxConditionNesting,
            @Range(from = 0, to = LanguageVersion.MINOR) final int minor) {
        checkLimits(maxConditionalNesting, maxConditionNesting);
        checkMinor(minor);
        return parser -> new XiniGrammar(parser, null, maxConditionalNesting, maxConditionNesting,
                ItemRules.SCRIPTS_WHEN_HEADER_ALLOWS, minor);
    }

    /**
     * Returns a XINI grammar factory for the files of the standard library.
     *
     * <p>Every script body is structured, the declaration forms that only library files use are accepted, and the
     * additions of minor version {@code 1} apply, because every library file declares {@code #xini 1.1}.
     *
     * @param maxConditionalNesting maximum number of open conditional groups, from 1 through 512
     * @param maxConditionNesting maximum parenthesis and prefix nesting in one condition, from 1 through 512
     * @return an immutable factory that creates one grammar per parser
     * @throws IllegalArgumentException if either limit lies outside 1 through 512
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Internal
    @Contract(pure = true)
    public static Function<Parser, XiniGrammar> xiniLibrary(
            @Range(from = 1, to = 512) final int maxConditionalNesting,
            @Range(from = 1, to = 512) final int maxConditionNesting) {
        checkLimits(maxConditionalNesting, maxConditionNesting);
        return parser -> new XiniGrammar(parser, null, maxConditionalNesting, maxConditionNesting,
                ItemRules.SCRIPTS_LIBRARY, 1);
    }

    /**
     * Validates the two bounded conditional limits shared by XINI factories.
     *
     * @param maxConditionalNesting maximum open groups
     * @param maxConditionNesting maximum condition nesting
     * @throws IllegalArgumentException if either limit lies outside 1 through 512
     */
    private static void checkLimits(final int maxConditionalNesting, final int maxConditionNesting) {
        if (maxConditionalNesting < 1 || maxConditionalNesting > 512) {
            throw new IllegalArgumentException(
                    "maxConditionalNesting must be in [1, 512]: " + maxConditionalNesting);
        }
        if (maxConditionNesting < 1 || maxConditionNesting > 512) {
            throw new IllegalArgumentException("maxConditionNesting must be in [1, 512]: " + maxConditionNesting);
        }
    }

    /**
     * Validates a minor language version that the grammar knows.
     *
     * @param minor minor version
     * @throws IllegalArgumentException if the version is not between {@code 0} and the newest one
     */
    private static void checkMinor(final int minor) {
        if (minor < 0 || minor > LanguageVersion.MINOR) {
            throw new IllegalArgumentException("minor must be in [0, " + LanguageVersion.MINOR + "]: " + minor);
        }
    }

    /**
     * Parses the contents of one complete file root.
     *
     * <p>The parsing driver owns and completes the {@link XiniKind#FILE} node. The selected item grammar consumes every
     * significant token and retains malformed source in recovery nodes.
     */
    public void file() {
        if (this.iniItems != null) {
            this.iniItems.file();
        } else {
            Objects.requireNonNull(this.xiniItems, "xiniItems").file();
        }
    }
}
