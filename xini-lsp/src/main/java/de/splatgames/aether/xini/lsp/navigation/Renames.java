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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Changes a name in every file that reads it, or in none.
 *
 * <p>Every place of the name is collected first, in open and in closed files. A place whose meaning cannot be told, a
 * file that cannot be read and a new name that would change what something means refuse the rename, with the place that
 * is in the way. The changed texts are loaded to decide the last question.
 *
 * <p>Functions, constants, types, their fields, variants and methods, quantity types and units, names from {@code use}
 * and the locals of a script can be renamed, and so can keys, sections, the functions of a section and the symbols that
 * a {@code #define} names. What the application or the standard library declares cannot.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class Renames {

    /**
     * The time that the search for files may take.
     */
    private static final long BUDGET = TimeUnit.SECONDS.toNanos(RenameScope.SECONDS);

    /**
     * The form of a unit's name.
     */
    @NotNull
    private static final Pattern UNIT = Pattern.compile("[A-Za-z]+");

    /**
     * The letters that make a leading zero the start of a number with another base, as in {@code 0x1F}.
     */
    @NotNull
    private static final Set<String> BASES = Set.of("x", "b", "o");

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private Renames() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the name at a caret.
     *
     * @param context the context of the request
     * @param offset the caret in UTF-16 units
     * @return the name to edit, a refusal for a name that somebody else owns, or {@code null} when nothing at the caret
     *         can be renamed
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
        Objects.requireNonNull(context, "context");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return RenameRefusal.of("This file belongs to the standard library, whose names cannot be changed.");
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null) {
                return null;
            }
            final PreprocessorSymbols.Symbol symbol = PreprocessorSymbols.at(load, offset);
            if (symbol != null) {
                final String owned = RenameSymbols.owner(load, symbol);
                return owned != null ? RenameRefusal.of(owned)
                        : RenameTarget.of(symbol.range()).withPlaceholder(symbol.name());
            }
            final Site site = load.meantAt(offset);
            if (site == null) {
                return null;
            }
            final RenamePaths.Segment segment = RenamePaths.segmentAt(load, site, offset);
            if (segment != null) {
                return prepare(load, segment);
            }
            final String written = load.text(site.file(), site.nameSpan());
            final NameTarget module = module(site);
            final String owner = module == null ? owner(site) : null;
            if (owner != null) {
                return RenameRefusal.of("`" + written + "` " + owner);
            }
            final NameTarget target = module == null ? NameTarget.of(load, site) : module;
            final TextRange range = touching(load, site, load.ownRange(site.nameSpan()), offset);
            final String name = ScriptIdentifiers.normalize(written);
            if (target == null || range == null || target instanceof NameTarget.PathTarget
                    || !name.equals(declaredName(load, target, name))) {
                return null;
            }
            return RenameTarget.of(range).withPlaceholder(name);
        } catch (final QueryFailedException failed) {
            return null;
        }
    }

    /**
     * Returns the range that a rename target shows: the name, and over the digits of a quantity the digits with their
     * unit, since a target has to touch the caret.
     *
     * @param load the load of the requesting document
     * @param site the site that is renamed
     * @param name the range of its name, or {@code null}
     * @param offset the caret
     * @return the range of the target, or {@code null} without a name
     * @since 0.2.0
     */
    @Nullable
    private static TextRange touching(@NotNull final NavigationLoad load, @NotNull final Site site,
                                      @Nullable final TextRange name, final int offset) {
        final Span digits = NavigationLoad.amount(site);
        final TextRange before = digits == null || name == null || offset >= name.start() ? null
                : load.ownRange(digits);
        return before == null ? name : TextRange.of(before.start(), name.end());
    }

    /**
     * Offers the segment of a path at the caret.
     *
     * @param load the load of the requesting document
     * @param segment the segment
     * @return the segment as a key is written, a refusal in an INI file, or {@code null} for a place that the editor
     *         does not know
     */
    @Nullable
    private static RenamePreparation prepare(@NotNull final NavigationLoad load,
                                             @NotNull final RenamePaths.Segment segment) {
        final TextRange range = load.ownRange(segment.name());
        if (range == null) {
            return null;
        }
        return RenamePaths.isIni(load, load.document())
                ? RenameRefusal.of("This is an INI file, in which nothing is renamed.")
                : RenameTarget.of(range).withPlaceholder(PathSegment.of(segment.target().path().last()).toString());
    }

    /**
     * Computes every change of a rename.
     *
     * @param context the context of the request
     * @param at the target of {@link #prepare(FeatureContext, int)}
     * @param newName the name that the user typed
     * @return the edit of all files, or a refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget at,
                                      @NotNull final String newName) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(at, "at");
        final String typed = ScriptIdentifiers.normalize(Objects.requireNonNull(newName, "newName"));
        final long start = System.nanoTime();
        try (NavigationLoad own = NavigationLoad.open(context)) {
            final PreprocessorSymbols.Symbol symbol = own == null ? null
                    : PreprocessorSymbols.at(own, at.range().start());
            if (symbol != null) {
                return rename(own, symbol, typed, () -> System.nanoTime() - start > BUDGET);
            }
            final Site site = own == null ? null : own.meantAt(at.range().start());
            final RenamePaths.Segment segment = site == null ? null
                    : RenamePaths.segmentAt(own, site, at.range().start());
            final NameTarget target = segment != null ? segment.target() : site == null ? null
                    : module(site) != null ? module(site) : NameTarget.nominal(site);
            if (target == null) {
                return RenameRefusal.of("Nothing here has a name that can be changed.");
            }
            final PathSegment parsed = segment == null ? null : PathSegment.tryParse(typed);
            final String name = parsed == null ? typed : parsed.name();
            final String oldName = segment == null ? ScriptIdentifiers.normalize(own.text(site.file(), site.nameSpan()))
                    : segment.target().path().last();
            final String wrong;
            if (segment != null && parsed == null) {
                wrong = unquoted(typed);
            } else if (name.equals(oldName)) {
                wrong = "This is the name already.";
            } else {
                wrong = segment == null ? wrong(target, name) : null;
            }
            if (wrong != null) {
                return RenameRefusal.of(wrong);
            }
            final RenameScope scope = RenameScope.of(own, target, site.file(), oldName, name,
                    () -> System.nanoTime() - start > BUDGET);
            final RenameRefusal refusal = scope.refusal() == null ? RenameProof.check(context, scope, name)
                    : scope.refusal();
            return refusal == null ? edits(target, scope.places(), NameText.notice(scope.texts())) : refusal;
        } catch (final QueryFailedException failed) {
            return RenameRefusal.of("The files could not be checked, so nothing was renamed.");
        }
    }

    /**
     * Computes every change of the rename of a symbol, all of which are in the requesting document.
     *
     * @param own the load of the requesting document
     * @param symbol the symbol at the caret
     * @param name the new name
     * @param spent tells whether the time for the search is over
     * @return the edit of the file, or a refusal
     */
    @NotNull
    private static RenameResult rename(@NotNull final NavigationLoad own,
                                       @NotNull final PreprocessorSymbols.Symbol symbol, @NotNull final String name,
                                       @NotNull final BooleanSupplier spent) {
        final String owned = RenameSymbols.owner(own, symbol);
        final String wrong = owned == null ? RenameSymbols.wrong(name) : owned;
        if (wrong != null) {
            return RenameRefusal.of(wrong);
        }
        final NameTarget target = new NameTarget.SymbolTarget(own.document(), symbol.name());
        final RenameScope scope = RenameScope.of(own, target, own.document(), symbol.name(), name, spent);
        final RenameRefusal refusal = scope.refusal() == null ? RenameProof.check(own.context(), scope, name)
                : scope.refusal();
        return refusal == null ? edits(target, scope.places(), RenameSymbols.notice(own, symbol.name())) : refusal;
    }

    /**
     * Builds the result of a rename that changes no meaning.
     *
     * @param target the renamed target
     * @param places the places to write, by file
     * @param texts what else to say about the name of a key or symbol, or {@code null}
     * @return the edit, with a word about the application when it may use the name too
     */
    @NotNull
    private static RenameResult edits(@NotNull final NameTarget target,
                                      @NotNull final Map<ResourceId, List<NamePlace>> places,
                                      @Nullable final String texts) {
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        for (final List<NamePlace> file : places.values()) {
            for (final NamePlace place : file) {
                edit.replace(place.host().file(), place.host().range(), place.replacement());
            }
        }
        final RenameResult.Edits result = RenameResult.of(edit.build());
        return switch (target) {
            case NameTarget.SegmentTarget _ -> result.withNotice("Renamed in " + places.size()
                    + (places.size() == 1 ? " file" : " files")
                    + ". Your application may read this key by its name; change it there too."
                    + (texts == null ? "" : ' ' + texts));
            case NameTarget.UnitTarget _, NameTarget.QuantityTarget _, NameTarget.VariantTarget _,
                 NameTarget.FieldTarget _ -> result.withNotice("Renamed in " + places.size()
                    + (places.size() == 1 ? " file" : " files")
                    + ". Your application may use this name too; change it there as well.");
            case NameTarget.SymbolTarget _ -> texts == null ? result : result.withNotice(texts);
            case NameTarget.ModuleTarget _ -> result.withNotice("Renamed in " + places.size()
                    + (places.size() == 1 ? " file" : " files")
                    + ". Your application may grant this module by its name; change it there too. Lines that are not "
                    + "active keep the old name.");
            default -> result;
        };
    }

    /**
     * Says why a text is no name of a key or section.
     *
     * @param typed the text
     * @return the reason, with the text in quotes when they would make it a name
     */
    @NotNull
    private static String unquoted(@NotNull final String typed) {
        try {
            final String quoted = PathSegment.of(typed).toString();
            if (PathSegment.tryParse(quoted) != null && !quoted.equals(typed)) {
                return "`" + typed + "` is no single name: write it in quotes, as in `" + quoted + "`.";
            }
        } catch (final IllegalArgumentException empty) {
            // an empty text or half a character is no name in quotes either
        }
        return "This cannot be the name of a key.";
    }

    /**
     * Says why a new name cannot be used, whatever else the files hold.
     *
     * @param target the renamed target
     * @param name the normalized new name
     * @return the reason, or {@code null} when the name has the right form
     */
    @Nullable
    private static String wrong(@NotNull final NameTarget target, @NotNull final String name) {
        final boolean unit = target instanceof NameTarget.UnitTarget;
        if (XiniKindSets.SCRIPT_RESERVED_WORDS.contains(name)) {
            return "`" + name + "` is a word of the language and cannot be a name.";
        }
        if (unit && !UNIT.matcher(name).matches()) {
            return "`" + name + "` cannot be the name of a unit: only the letters a to z and A to Z can.";
        }
        if (unit && BASES.contains(name)) {
            return "`" + name + "` cannot be the name of a unit: `0" + name + "` starts a number.";
        }
        if (!unit && (!ScriptIdentifiers.isIdentifier(name) || name.equals("_"))) {
            return "`" + name + "` cannot be a name: use letters, digits and `_`, and do not start with a digit.";
        }
        return null;
    }

    /**
     * Returns the target of a rename that starts at the name of a `#module` line or at the module name in front of a
     * {@code ::}.
     *
     * <p>Only a name of one identifier can be renamed; the parts of a dotted name are refused. A path renames the
     * module of the file that it leads to, as the {@code #module} line of that file does; a path to a module that no
     * loaded file declares, or to a text of the library, has nothing to rename.
     *
     * @param site the site at the caret
     * @return the module, or {@code null} for every other site
     */
    @Nullable
    private static NameTarget module(@NotNull final Site site) {
        return switch (site) {
            case final Site.HeaderName header when header.module() && !header.name().contains(".") ->
                    new NameTarget.ModuleTarget(header.file(), header.name());
            case final Site.ModulePart part when part.target() != null && !part.module().contains(".")
                    && !LibraryDocuments.isLibrary(VfsPath.of(part.target())) ->
                    new NameTarget.ModuleTarget(part.target(), part.module());
            default -> null;
        };
    }

    /**
     * Says whose name a site is, when a file cannot change it.
     *
     * @param site the site
     * @return the rest of a sentence that starts with the name, or {@code null} for a name of a file
     */
    @Nullable
    private static String owner(@NotNull final Site site) {
        return switch (site) {
            case Site.BuiltInType _, Site.BuiltInName _ -> "belongs to the standard library and cannot be renamed.";
            case Site.BuiltInUnit _ -> "is a unit of the language and cannot be renamed.";
            case Site.ModulePart _ -> "is part of a module name, which the application and other files use.";
            case final Site.HeaderName header when header.module() ->
                    "is a module name, which the application and other files use.";
            case final Site.ItemUse use when isExternal(use.item()) ->
                    "is provided by the application under this name.";
            case final Site.ItemName item when isExternal(item.item()) ->
                    "is provided by the application under this name.";
            default -> null;
        };
    }

    /**
     * Reports whether the application provides an item.
     *
     * @param item the item
     * @return whether it does
     */
    private static boolean isExternal(@NotNull final XiniSymbol.Item item) {
        return item.kind() == ItemKind.EXTERN_FN || item.kind() == ItemKind.EXTERN_CAPABILITY;
    }

    /**
     * Returns the name that the declaration of a target has.
     *
     * @param load the load of the requesting document
     * @param target the target
     * @param written the name at the caret
     * @return the declared name; the written one for an alias and a local, which are always written the same
     */
    @NotNull
    private static String declaredName(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                                       @NotNull final String written) {
        return switch (target) {
            case final NameTarget.ItemTarget item -> ScriptSites.nameOf(load.load(), item.item());
            case final NameTarget.QuantityTarget quantity -> quantity.name();
            case final NameTarget.UnitTarget unit -> unit.unit();
            case final NameTarget.FieldTarget field -> field.name();
            case final NameTarget.MethodTarget method -> method.name();
            case final NameTarget.ModuleTarget module -> module.name();
            case final NameTarget.VariantTarget variant -> variant.name();
            case NameTarget.AliasTarget _, NameTarget.LocalTarget _, NameTarget.PathTarget _,
                 NameTarget.SegmentTarget _, NameTarget.SymbolTarget _ -> written;
        };
    }
}
