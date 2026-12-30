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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Holds one parsed file with its detected level, source unit and immutable diagnostics.
 *
 * <p>Parsing is lossless and malformed input returns diagnostics instead of throwing. A file at XINI level uses the
 * XINI grammar; a file at INI level uses the grammar of the selected loader profile. The profile retained in the
 * options of a XINI-level document has no effect on its syntax. The tree and text stay in the document layer;
 * resolved snapshots contain neither. Instances are immutable and thread-safe.
 *
 * <h2>An advanced API built on Aether Nodes</h2>
 * A document is the syntax layer of XINI, and it speaks the types of the framework it is built on: its source unit,
 * syntax tree and diagnostic list are framework types, an operation takes a framework cancellation token, and a
 * cancelled operation throws the framework's cancellation exception. It is meant for tools such as formatters, editors
 * and analysers that work with the framework anyway. It is experimental and may change in a minor release. An
 * application that loads and reads configuration uses the facade {@code de.splatgames.aether.xini.Xini} instead, which
 * states no framework type.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseDocument :
 * final FileView file = XiniDocument.parse("app.ini", "[server]\nport = 8080\n").view();
 * return file == null ? "missing" : file.syntax().kind().name();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniDocument {

    /**
     * Loaded image, absent for standalone parsing.
     */
    @Nullable
    private final XiniFileImage image;
    /**
     * Detected language level and reason.
     */
    @NotNull
    private final LevelDetection detection;
    /**
     * Source unit owned by the parse.
     */
    @NotNull
    private final SourceUnit unit;
    /**
     * Actual parse options after level selection.
     */
    @NotNull
    private final XiniParseOptions options;
    /**
     * Loader profile retained across automatic language-level changes.
     */
    @NotNull
    private final XiniProfile retainedProfile;
    /**
     * Code point that splits INI section names, or the disabled sentinel.
     */
    private final int iniSectionSeparator;
    /**
     * Whether extension-selected XINI text requires a marker after an edit.
     */
    private final boolean markerRequired;
    /**
     * Whether this instance was reparsed from edited text.
     */
    private final boolean edited;
    /**
     * Lossless syntax tree.
     */
    @NotNull
    private final SyntaxTree syntax;
    /**
     * Finished immutable diagnostics.
     */
    @NotNull
    private final DiagnosticList diagnostics;
    /**
     * Cached deterministic hash.
     */
    private final int hash;

    /**
     * Stores one completed parse.
     *
     * @param image loaded image, or {@code null}
     * @param detection detected level
     * @param unit parsed source unit
     * @param options actual parse options
     * @param retainedProfile loader profile retained if automatic detection later selects INI
     * @param iniSectionSeparator INI section-name separator, or the disabled sentinel
     * @param markerRequired whether extension-selected XINI text requires a marker
     * @param edited whether the document was reparsed from edited text
     * @param parse completed parse
     */
    private XiniDocument(@Nullable final XiniFileImage image, @NotNull final LevelDetection detection,
                         @NotNull final SourceUnit unit, @NotNull final XiniParseOptions options,
                         @NotNull final XiniProfile retainedProfile, final int iniSectionSeparator,
                         final boolean markerRequired, final boolean edited, @NotNull final XiniParse parse) {
        this.image = image;
        this.detection = detection;
        this.unit = unit;
        this.options = options;
        this.retainedProfile = retainedProfile;
        this.iniSectionSeparator = iniSectionSeparator;
        this.markerRequired = markerRequired;
        this.edited = edited;
        this.syntax = parse.tree();
        this.diagnostics = documentDiagnostics(image, detection, unit, markerRequired, edited, parse);
        int accumulated = 31 * detection.hashCode() + options.hashCode();
        accumulated = 31 * accumulated + retainedProfile.id().hashCode();
        accumulated = 31 * accumulated + iniSectionSeparator;
        accumulated = 31 * accumulated + Boolean.hashCode(markerRequired);
        accumulated = 31 * accumulated + Objects.hashCode(image);
        accumulated = 31 * accumulated + unit.id().hashCode();
        accumulated = 31 * accumulated + unit.name().hashCode();
        this.hash = 31 * accumulated + unit.text().hashCode();
    }

    /**
     * Copies a document into another source map.
     *
     * @param source document to copy
     * @param unit unit with the id and text of the document's unit
     * @since 0.2.0
     */
    private XiniDocument(@NotNull final XiniDocument source, @NotNull final SourceUnit unit) {
        this.image = source.image;
        this.detection = source.detection;
        this.unit = unit;
        this.options = source.options;
        this.retainedProfile = source.retainedProfile;
        this.iniSectionSeparator = source.iniSectionSeparator;
        this.markerRequired = source.markerRequired;
        this.edited = source.edited;
        this.syntax = source.syntax;
        this.diagnostics = source.diagnostics;
        this.hash = source.hash;
    }

    /**
     * Parses standalone text without cancellation.
     *
     * @param name source display name used for level detection
     * @param text complete decoded text
     * @return a new immutable document
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniDocument parse(@NotNull final String name, @NotNull final String text) {
        return parse(name, text, Cancellation.NONE);
    }

    /**
     * Parses standalone text with cooperative cancellation.
     *
     * @param name source display name used for level detection
     * @param text complete decoded text
     * @param cancellation cooperative token
     * @return a new immutable document
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static XiniDocument parse(@NotNull final String name, @NotNull final String text,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cancellation, "cancellation");
        final SourceText source = SourceText.of(name, text);
        final SourceUnit unit = SourceUnit.standalone(source);
        final LevelDetection detection = XiniLanguage.detectLevel(source, null, name);
        final XiniParseOptions options = languageOptions(detection, XiniProfile.INI_1, SyntaxLimits.defaults());
        final XiniParse parse = languageFor(detection.level(), options).parse(unit, cancellation);
        return new XiniDocument(null, detection, unit, options, XiniProfile.INI_1,
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR, false, false, parse);
    }

    /**
     * Parses one loaded image in its source-map lineage.
     *
     * @param image immutable loaded file image
     * @param unit source unit whose text equals the image text
     * @param options options of the load
     * @param cancellation cooperative token
     * @return a new immutable document
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the unit and image contain different text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static XiniDocument parse(@NotNull final XiniFileImage image, @NotNull final SourceUnit unit,
                                     @NotNull final XiniLoadOptions options,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(cancellation, "cancellation");
        if (!unit.text().equals(image.text())) {
            throw new IllegalArgumentException("unit text must equal image text");
        }
        final LevelDetection detection = XiniLanguage.detectLevel(
                image.text(), options.forcedLevel(), image.text().name());
        final XiniParseOptions parseOptions = languageOptions(
                detection, options.profile(), options.syntaxLimits());
        final XiniParse parse = languageFor(detection.level(), parseOptions).parse(unit, cancellation);
        return new XiniDocument(image, detection, unit, parseOptions, options.profile(),
                options.iniSectionSeparator(), options.isMarkerRequired(), false, parse);
    }

    /**
     * Builds the document of a loaded image from a parse of its text.
     *
     * @param image image to load
     * @param unit source unit whose text equals the image text
     * @param options options of the load
     * @param parse parse of the same text, of any unit
     * @return the document that {@link #parse(XiniFileImage, SourceUnit, XiniLoadOptions, Cancellation)} gives, or
     *         {@code null} when the parse is one of another text, level or grammar
     * @since 0.2.0
     */
    @Nullable
    static XiniDocument ofParse(@NotNull final XiniFileImage image, @NotNull final SourceUnit unit,
                                @NotNull final XiniLoadOptions options, @NotNull final XiniParse parse) {
        if (!unit.text().equals(image.text()) || !parse.isParseOf(image.text())) {
            return null;
        }
        final LevelDetection detection = XiniLanguage.detectLevel(
                image.text(), options.forcedLevel(), image.text().name());
        final XiniParseOptions parseOptions = languageOptions(
                detection, options.profile(), options.syntaxLimits());
        // one language object stands for one grammar, which the options of a library file do not tell
        return parse.language() != languageFor(detection.level(), parseOptions) ? null
                : new XiniDocument(image, detection, unit, parseOptions, options.profile(),
                        options.iniSectionSeparator(), options.isMarkerRequired(), false, parse.withUnit(unit));
    }

    /**
     * Reports whether parsing a loaded image would give this document again.
     *
     * @param candidate image to parse
     * @param target source unit of the image
     * @param choices options of the load
     * @return whether content, unit id and every parsing choice are the same
     * @since 0.2.0
     */
    boolean isParseOf(@NotNull final XiniFileImage candidate, @NotNull final SourceUnit target,
                      @NotNull final XiniLoadOptions choices) {
        final XiniLevel forced = this.detection.reason() == LevelDetection.Reason.FORCED ? this.level() : null;
        return !this.edited && candidate.equals(this.image) && target.id().equals(this.unit.id())
                && target.text().equals(candidate.text()) && forced == choices.forcedLevel()
                && this.retainedProfile == choices.profile() && this.options.limits().equals(choices.syntaxLimits())
                && this.iniSectionSeparator == choices.iniSectionSeparator()
                && this.markerRequired == choices.isMarkerRequired();
    }

    /**
     * Returns this document with the same unit of another source map.
     *
     * <p>Spans name a unit by its id, so tree and diagnostics stay valid without a copy.
     *
     * @param target unit with the id and text of this document's unit
     * @return the document of that unit
     * @throws IllegalArgumentException if the id or the text differs
     * @since 0.2.0
     */
    @NotNull
    XiniDocument rebased(@NotNull final SourceUnit target) {
        if (!target.id().equals(this.unit.id()) || !target.text().equals(this.unit.text())) {
            throw new IllegalArgumentException("the unit must have the id and the text of the document");
        }
        return new XiniDocument(this, target);
    }

    /**
     * Returns an edited copy reparsed with the retained source and language choices, without cancellation.
     *
     * <p>Behaves like {@link #withText(String, Cancellation)} with {@link Cancellation#NONE}, for a caller that never
     * cancels an edit.
     *
     * @param text complete edited decoded text
     * @return a new immutable edited document
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if {@code text} exceeds the framework source limit
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    public XiniDocument withText(@NotNull final String text) {
        return this.withText(text, Cancellation.NONE);
    }

    /**
     * Returns an edited copy reparsed with the retained source and language choices.
     *
     * <p>Level detection runs again so adding or removing a marker can change an automatically selected level, and
     * a changed version decides anew about the forms that depend on it. A
     * host-forced level stays forced. The loaded image, removed byte-order-mark length, source name, INI profile,
     * syntax limits, marker requirement and INI section separator are retained. Malformed edited text is represented
     * by the returned document and its diagnostics rather than by an exception.
     *
     * @param text complete edited decoded text
     * @param cancellation cooperative cancellation token
     * @return a new immutable edited document
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if {@code text} exceeds the framework source limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public XiniDocument withText(@NotNull final String text, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cancellation, "cancellation");
        final SourceText source = SourceText.of(this.unit.name(), text, this.unit.text().bomLength());
        final SourceUnit editedUnit = SourceUnit.standalone(source);
        final XiniLevel forced = this.detection.reason() == LevelDetection.Reason.FORCED ? this.level() : null;
        final LevelDetection editedDetection = XiniLanguage.detectLevel(source, forced, this.unit.name());
        final XiniParseOptions editedOptions = editedDetection.level() == this.level()
                ? this.options.forVersion(editedDetection)
                : languageOptions(editedDetection, this.retainedProfile, this.options.limits());
        final XiniParse parse = languageFor(editedDetection.level(), editedOptions).parse(editedUnit, cancellation);
        return new XiniDocument(this.image, editedDetection, editedUnit, editedOptions, this.retainedProfile,
                this.iniSectionSeparator, this.markerRequired, true, parse);
    }

    /**
     * Selects actual grammar options after level detection.
     *
     * @param detection detected level and version
     * @param profile requested INI profile
     * @param limits syntax limits
     * @return immutable parse options
     */
    @NotNull
    private static XiniParseOptions languageOptions(@NotNull final LevelDetection detection,
                                                    @NotNull final XiniProfile profile,
                                                    @NotNull final SyntaxLimits limits) {
        final XiniProfile selected = detection.level() == XiniLevel.INI ? profile : XiniProfile.INI_1;
        return XiniParseOptions.defaults().withProfile(selected).withLimits(limits).forVersion(detection);
    }

    /**
     * Provides the grammar selected by the detected language level.
     *
     * @param level detected language level
     * @param options actual parse options
     * @return configured immutable language
     * @throws NullPointerException if {@code level} or {@code options} is {@code null}
     */
    @NotNull
    private static XiniLanguage languageFor(@NotNull final XiniLevel level,
                                            @NotNull final XiniParseOptions options) {
        return XiniLanguage.of(level, options);
    }

    /**
     * Adds the extension-selected marker diagnostic to standalone and edited documents.
     *
     * <p>Unedited loaded documents receive the diagnostic from the header query. Keeping that report out of their
     * document diagnostics prevents duplication, while an edited copy retains the load's marker requirement.
     *
     * @param image loaded image, or {@code null} for standalone text
     * @param detection effective level detection
     * @param unit parsed source unit
     * @param markerRequired whether the retained load choice requires a marker
     * @param edited whether the document was reparsed from edited text
     * @param parse completed syntax parse
     * @return immutable diagnostics in parse order followed by the applicable marker diagnostic
     */
    @NotNull
    private static DiagnosticList documentDiagnostics(@Nullable final XiniFileImage image,
                                                      @NotNull final LevelDetection detection,
                                                      @NotNull final SourceUnit unit,
                                                      final boolean markerRequired, final boolean edited,
                                                      @NotNull final XiniParse parse) {
        final DiagnosticList parsed = parse.diagnostics();
        if (image != null && !edited) {
            return parsed;
        }
        if (detection.level() != XiniLevel.XINI || detection.marker() != LevelDetection.MarkerState.NONE
                || detection.reason() != LevelDetection.Reason.EXTENSION) {
            return parsed;
        }
        final Span insertion = Span.of(unit.id(), 0, 0);
        final XiniSyntaxCodes code = markerRequired ? XiniSyntaxCodes.MARKER_REQUIRED : XiniSyntaxCodes.MISSING_MARKER;
        final Diagnostic.Builder missing = Diagnostic.builder(code,
                        code.message(Arg.code("file", bounded(unit.name()))))
                .label(Label.primary(insertion))
                .help("add `#xini 1` as the first line");
        final Suggestion marker = TextFixes.marker(unit.id(), unit.text().asString());
        if (marker != null) {
            final Diagnostic.Builder _ = missing.suggest(marker);
        }
        return parsed.concat(DiagnosticList.of(List.of(missing.build())));
    }

    /**
     * Returns the loaded image when the document came from a resolver.
     *
     * <p>An edited copy retains the image of the document from which it was created. The image therefore describes the
     * original loaded bytes and encoding choices; {@link #text()} contains the edited decoded text.
     *
     * @return the image, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniFileImage image() {
        return this.image;
    }

    /**
     * Returns complete decoded text.
     *
     * @return the exact parsed text
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.unit.text().asString();
    }

    /**
     * Returns the lossless syntax tree.
     *
     * @return the immutable tree
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree syntax() {
        return this.syntax;
    }

    /**
     * Returns the syntax and document-header diagnostics without copying.
     *
     * @return the same immutable list on every call
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the detected language level.
     *
     * @return {@link LevelDetection#level()}
     */
    @NotNull
    @Contract(pure = true)
    public XiniLevel level() {
        return this.detection.level();
    }

    /**
     * Returns complete level-detection facts.
     *
     * @return the immutable detection result
     */
    @NotNull
    @Contract(pure = true)
    public LevelDetection detection() {
        return this.detection;
    }

    /**
     * Returns the source unit represented by every span.
     *
     * @return the parsed source unit
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the profile and limits actually used to parse.
     *
     * @return immutable parse options
     */
    @NotNull
    @Contract(pure = true)
    public XiniParseOptions options() {
        return this.options;
    }

    /**
     * Returns the code point that splits INI section names into path segments.
     *
     * <p>The sentinel {@link XiniLoadOptions#NO_INI_SECTION_SEPARATOR} keeps every INI section name opaque. Standalone
     * documents use the sentinel. The setting has no effect at XINI level but is retained by edited copies.
     *
     * @return the separator code point, or {@link XiniLoadOptions#NO_INI_SECTION_SEPARATOR}
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Character.MAX_CODE_POINT) int iniSectionSeparator() {
        return this.iniSectionSeparator;
    }

    /**
     * Returns a fresh typed root view when the tree root is a file.
     *
     * @return a file view, or {@code null}
     */
    @Nullable
    @Contract(value = "-> new", pure = true)
    public FileView view() {
        return this.syntax.root().kind().equals(XiniKind.FILE.kind()) ? new FileView(this.syntax.root()) : null;
    }

    /**
     * Compares source identity, level detection and parsing choices, from which tree and diagnostics follow.
     *
     * @param other value to compare
     * @return whether both documents represent the same parse input
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final XiniDocument that)
                || !Objects.equals(this.image, that.image)
                || !this.detection.equals(that.detection)
                || !this.options.equals(that.options)
                || this.retainedProfile != that.retainedProfile
                || this.iniSectionSeparator != that.iniSectionSeparator
                || this.markerRequired != that.markerRequired
                || !this.unit.id().equals(that.unit.id())) {
            return false;
        }
        return (!this.edited && !that.edited && this.image != null)
                || (this.unit.name().equals(that.unit.name()) && this.unit.text().equals(that.unit.text()));
    }

    /**
     * Returns the cached deterministic source-and-level hash.
     *
     * @return a structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns source name, level and diagnostic count without source content.
     *
     * @return a bounded document summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniDocument[" + bounded(this.unit.name()) + ", " + this.level() + ", " + this.diagnostics.size()
                + " diagnostics]";
    }

    /**
     * Truncates a display name without splitting a surrogate pair.
     *
     * @param value source name
     * @return bounded name
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
