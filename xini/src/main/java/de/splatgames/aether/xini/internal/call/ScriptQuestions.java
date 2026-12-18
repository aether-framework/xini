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

package de.splatgames.aether.xini.internal.call;

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Answers the questions a host asks about the scripts and modifiers of one published state.
 *
 * <p>A computed value is visible in every read of the state; a function, mutating function or check is not an entry,
 * so the answers about it come from {@link XiniScriptQueries#SCRIPT_FORMS}. That query is asked only when the
 * ordinary read finds nothing at the path and the load has a file above the INI level, so a plain INI load never runs
 * a script query.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptQuestions {

    /**
     * Prevents instantiation of this static helper.
     */
    private ScriptQuestions() {
    }

    /**
     * Reports whether a path is a computed value, function, mutating function or check in the current state.
     *
     * @param state the published state
     * @param path absolute path
     * @return whether a script defines the path
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean isComputed(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            return false;
        }
        final EntryRead read = state.read(path);
        return switch (read.kind()) {
            case COMPUTED -> true;
            case VALUE -> false;
            case ABSENT -> item(state, path) != null;
        };
    }

    /**
     * Reports whether a path carries a modifier itself or through its section and the ancestors of the section.
     *
     * @param state the published state
     * @param path absolute path
     * @param modifier the modifier
     * @return whether the path exists and the modifier applies to it
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean hasModifier(@NotNull final PublishedState state, @NotNull final XiniPath path,
                               @NotNull final XiniModifier modifier) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(modifier, "modifier");
        if (path.isRoot() || !state.has(path)) {
            return false;
        }
        final ResolvedEntry entry = state.resolvedEntry(path);
        if (entry != null && entry.modifiers().contains(modifier)) {
            return true;
        }
        for (final SectionDeclaration declaration : state.snapshot().sectionDeclarations()) {
            if (path.startsWith(declaration.path()) && declaration.modifiers().contains(modifier)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the source of the script at a path.
     *
     * @param state the published state
     * @param base absolute path of the asking view
     * @param path absolute path
     * @param required whether an absent path throws instead of answering {@code null}
     * @return the source, or {@code null} for an absent path when not required
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniMissingKeyException if the path is absent and {@code required} is set
     * @throws XiniTypeException if the path holds data
     * @throws XiniScriptDeniedException if the defining file keeps no script text
     */
    @Nullable
    public static ScriptText text(@NotNull final PublishedState state, @NotNull final XiniPath base,
                           @NotNull final XiniPath path, final boolean required) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(path, "path");
        final EntryRead read = path.isRoot()
                ? EntryRead.absent(path, null, state.hasSection(path), false) : state.read(path);
        if (read.kind() == EntryRead.Kind.COMPUTED) {
            final EffectiveScriptMode mode = AccessFailures.scriptMode(state, path);
            if (!mode.retainsScriptText()) {
                final Failure failure = AccessFailures.scriptDenied(state, base, path, "getScriptText");
                throw Exceptions.scriptDenied(failure, path, mode);
            }
            final XiniValue value = Objects.requireNonNull(read.value(), "computed value");
            if (value instanceof XiniValue.Secret) {
                return masked(((XiniValue.Script) SecretPayloads.unmask(value)).script());
            }
            return ((XiniValue.Script) value).script();
        }
        if (read.kind() == EntryRead.Kind.VALUE) {
            final XiniValue value = Objects.requireNonNull(read.value(), "value");
            throw Exceptions.type(AccessFailures.notComputed(state, path), path, "computed value",
                    value.type().name());
        }
        final ScriptForms.Form form = path.isRoot() ? null : item(state, path);
        if (form != null) {
            final ScriptText text = form.text();
            if (text == null) {
                final Failure failure = AccessFailures.scriptTextDenied(
                        state, base, path, form.definition().file().resource());
                throw Exceptions.scriptDenied(failure, path,
                        AccessFailures.scriptMode(state, form.definition().file().resource()));
            }
            return secretForm(state, form, text) ? masked(text) : text;
        }
        if (!required) {
            return null;
        }
        final String suggestion = path.isRoot() ? null : AccessFailures.suggestion(state.snapshot(), path);
        final Failure failure = AccessFailures.missingKey(
                state, base, path, "getScriptText", read.isSection(), suggestion);
        throw Exceptions.missingKey(failure, path, suggestion);
    }

    /**
     * Replaces the source of a secret script by the mask and keeps its position.
     *
     * <p>A literal inside the script of a {@code secret} key, of a secret function and of a check that reads a secret
     * is as secret as the value, so its source is masked like every other untyped view of the key.
     *
     * @param text the retained source
     * @return the masked source at the same file, line and column
     */
    @NotNull
    private static ScriptText masked(@NotNull final ScriptText text) {
        return ScriptText.of(XiniValue.MASK, text.file(), text.line(), text.column());
    }

    /**
     * Reports whether a function, mutating function or check is secret, by its declaration or by what it reads.
     *
     * @param state the published state
     * @param form the winning form
     * @param text the retained source of the form
     * @return whether the source of the form is masked
     */
    private static boolean secretForm(@NotNull final PublishedState state, @NotNull final ScriptForms.Form form,
                                      @NotNull final ScriptText text) {
        return state.evaluator().get(XiniScriptQueries.KEY_FACTS, form.definition()).secret()
                || state.scripts().isSecretFunction(form.definition().path())
                || (form.kind() == ScriptForms.Kind.CHECK && readsSecret(state, form, text));
    }

    /**
     * Reports whether a check names a secret key.
     *
     * <p>This is conservative: a check that reads a secret may quote its literal, so its source is masked as the
     * source of a secret is, although the check itself may well be harmless. A check that runs is asked for its read
     * set. A check that does not run, as under the {@code text} ceiling, has no read set, so its source is searched
     * for the name of every secret key instead. A path that a check builds at run time is not seen.
     *
     * @param state the published state
     * @param form the check
     * @param text the retained source of the check
     * @return whether the check names a secret key
     */
    private static boolean readsSecret(@NotNull final PublishedState state, @NotNull final ScriptForms.Form form,
                                       @NotNull final ScriptText text) {
        final ReadSet reads = state.evaluator().get(XiniScriptQueries.KEY_READS, form.definition());
        for (final ReadSite site : reads.sites()) {
            if (site.target() instanceof final ConfigurationTarget.Key key
                    && hasModifier(state, key.path(), XiniModifier.SECRET)) {
                return true;
            }
        }
        if (form.runs()) {
            return false;
        }
        for (final XiniPath path : state.snapshot().paths()) {
            if (mentions(text.source(), path.last()) && hasModifier(state, path, XiniModifier.SECRET)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a source holds a name as a whole word.
     *
     * @param source the script source
     * @param name a path segment
     * @return whether the name occurs with no identifier character before or after it
     */
    private static boolean mentions(@NotNull final String source, @NotNull final String name) {
        if (name.isEmpty()) {
            return false;
        }
        int from = source.indexOf(name);
        while (from >= 0) {
            final int end = from + name.length();
            final boolean before = from > 0 && Character.isJavaIdentifierPart(source.charAt(from - 1));
            final boolean after = end < source.length() && Character.isJavaIdentifierPart(source.charAt(end));
            if (!before && !after) {
                return true;
            }
            from = source.indexOf(name, from + 1);
        }
        return false;
    }

    /**
     * Returns the winning function, mutating function or check at a path the ordinary read found absent.
     *
     * @param state the published state
     * @param path absolute path
     * @return the form, or {@code null} when none wins or the live state changed the path
     */
    @Nullable
    static ScriptForms.Form item(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        if (state.isModified(path) || !scripted(state)) {
            return null;
        }
        final ScriptForms forms = state.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, state.snapshot().load());
        final ScriptForms.Form form = forms.winner(path);
        return form == null || form.kind() == ScriptForms.Kind.COMPUTED ? null : form;
    }

    /**
     * Returns the paths whose winning definition is a function, mutating function or check.
     *
     * <p>These paths hold no value, so an edit planner refuses to set or remove them.
     *
     * @param state the published state
     * @return the paths, empty for a load without a file above the INI level
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @NotNull
    public static List<XiniPath> itemPaths(@NotNull final PublishedState state) {
        Objects.requireNonNull(state, "state");
        if (!scripted(state)) {
            return List.of();
        }
        final ScriptForms forms = state.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, state.snapshot().load());
        final Set<XiniPath> paths = new LinkedHashSet<>();
        for (final ScriptForms.Form form : forms.forms()) {
            final XiniPath path = form.definition().path();
            if (form.kind() != ScriptForms.Kind.COMPUTED && form.equals(forms.winner(path))) {
                paths.add(path);
            }
        }
        return List.copyOf(paths);
    }

    /**
     * Names a script that reads a key through a static path.
     *
     * <p>Only scripts that run count, so a file that denies scripts has no reader. The readers are those of the loaded
     * files; a script replaced since the load is not considered.
     *
     * @param state the published state
     * @param path absolute key path
     * @return the dotted path of a form or the name of a function that reads the key, or {@code null} when none does
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String staticReader(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        if (!scripted(state)) {
            return null;
        }
        final ScriptForms forms = state.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, state.snapshot().load());
        final List<ScriptForms.Reader> readers = forms.staticReaders(path);
        return readers.isEmpty() ? null : readers.getFirst().name();
    }

    /**
     * Reports whether a file of the load is above the INI level and so may define scripts.
     *
     * @param state the published state
     * @return whether a script query can find anything
     */
    static boolean scripted(@NotNull final PublishedState state) {
        for (final XiniFile file : state.snapshot().files()) {
            if (file.level() != XiniLevel.INI) {
                return true;
            }
        }
        return false;
    }
}
