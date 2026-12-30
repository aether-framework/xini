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

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Chooses branches of the preprocessor and values of keys, so that a load reads what it passes over otherwise.
 *
 * <p>The result is the text of the file with blanks in the place of what is in the way: the lines of the chosen
 * conditions, their other branches, and the other lines that give a chosen key its value. Every other character keeps
 * its offset. A condition that stands in the file several times has the same outcome everywhere.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BranchChoice {

    /**
     * The start of the line that ends a condition.
     */
    private static final String END = "#endif";

    /**
     * The file.
     */
    @NotNull
    private final FileView view;

    /**
     * The chosen branches, by group.
     */
    @NotNull
    private final Map<Integer, ConditionResult> branches = new HashMap<>();

    /**
     * The conditions that hold or fail in the chosen branches.
     */
    @NotNull
    private final Map<String, Boolean> decided = new HashMap<>();

    /**
     * The lines that keep their value, by key.
     */
    @NotNull
    private final Map<XiniPath, TextRange> kept = new HashMap<>();

    /**
     * Creates a choice that changes nothing.
     *
     * @param view the file
     */
    BranchChoice(@NotNull final FileView view) {
        this.view = view;
    }

    /**
     * Chooses the branches and the value around an offset.
     *
     * @param offset the offset
     * @return whether that is possible beside what is chosen already; if not, nothing has changed
     */
    boolean add(final int offset) {
        final Map<Integer, ConditionResult> around = new HashMap<>();
        final Map<String, Boolean> conditions = new HashMap<>();
        final List<ConditionResult> all = this.view.items().conditions();
        for (int index = this.view.items().branchAt(offset); index >= 0; index = all.get(index).parent()) {
            final ConditionResult branch = all.get(index);
            final ConditionResult present = this.branches.get(branch.group());
            if (present != null && !present.equals(branch)) {
                return false;
            }
            around.put(branch.group(), branch);
            for (final ConditionResult other : this.view.groups().get(branch.group())) {
                final boolean reached = other.equals(branch);
                final Condition condition = this.condition(other);
                if (condition != null) {
                    // a branch in a branch that contradicts it is dead, and the outer one decides
                    conditions.putIfAbsent(condition.text(), reached == condition.holds());
                }
                if (reached) {
                    break;
                }
            }
        }
        for (final Map.Entry<String, Boolean> condition : conditions.entrySet()) {
            if (!condition.getValue().equals(this.decided.getOrDefault(condition.getKey(), condition.getValue()))) {
                return false;
            }
        }
        final FileView.Line line = this.view.lineAt(offset);
        if (line != null && !line.range().equals(this.kept.getOrDefault(line.path(), line.range()))) {
            return false;
        }
        this.branches.putAll(around);
        this.decided.putAll(conditions);
        if (line != null) {
            this.kept.put(line.path(), line.range());
        }
        return true;
    }

    /**
     * Reports whether nothing is chosen, so that the text is the one of the file.
     *
     * @return whether nothing is
     */
    boolean isEmpty() {
        return this.branches.isEmpty() && this.kept.isEmpty();
    }

    /**
     * Returns the text in which the chosen places are read.
     *
     * @return the text, as long as that of the file
     */
    @NotNull
    String text() {
        final char[] text = this.view.text().toCharArray();
        for (final Map.Entry<Integer, List<ConditionResult>> group : this.view.groups().entrySet()) {
            final List<ConditionResult> members = group.getValue();
            final ConditionResult own = this.branches.get(group.getKey());
            final List<ConditionResult> chosen = own != null ? List.of(own) : this.decide(members);
            if (chosen == null) {
                continue;
            }
            final int start = members.getFirst().directive().start();
            final int end = this.end(members.getLast().body().end());
            if (chosen.isEmpty()) {
                blank(text, start, end);
            } else {
                blank(text, start, chosen.getFirst().body().start());
                blank(text, chosen.getFirst().body().end(), end);
            }
        }
        for (final FileView.Line line : this.view.lines()) {
            final TextRange value = this.kept.get(line.path());
            if (value != null && !value.equals(line.range())) {
                blank(text, line.range().start(), line.range().end());
            }
        }
        return new String(text);
    }

    /**
     * Finds the branch of another condition that the decided conditions lead to.
     *
     * @param members the branches of the condition
     * @return the branch, empty when none is taken, or {@code null} when that is not decided
     */
    @Nullable
    private List<ConditionResult> decide(@NotNull final List<ConditionResult> members) {
        for (final ConditionResult member : members) {
            final Condition condition = this.condition(member);
            if (condition == null) {
                return List.of(member);
            }
            final Boolean value = this.decided.get(condition.text());
            if (value == null) {
                return null;
            }
            if (value == condition.holds()) {
                return List.of(member);
            }
        }
        return List.of();
    }

    /**
     * Returns what the line of a branch asks.
     *
     * @param branch the branch
     * @return the condition, or {@code null} for an {@code #else}
     */
    @Nullable
    private Condition condition(@NotNull final ConditionResult branch) {
        final String line = this.view.text().substring(branch.directive().start(), branch.directive().end()).strip();
        int end = 1;
        while (end < line.length() && Character.isLetter(line.charAt(end))) {
            end++;
        }
        final String asked = line.substring(Math.min(end, line.length())).strip();
        return switch (line.substring(0, Math.min(end, line.length()))) {
            case "#else" -> null;
            case "#ifdef", "#elifdef" -> new Condition("defined(" + asked + ")", true);
            case "#ifndef", "#elifndef" -> new Condition("defined(" + asked + ")", false);
            default -> new Condition(asked, true);
        };
    }

    /**
     * Returns the end of a condition.
     *
     * @param offset the end of its last branch
     * @return the end of the {@code #endif} there, or the offset itself when there is none
     */
    private int end(final int offset) {
        final String text = this.view.text();
        int at = offset;
        while (at < text.length() && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) {
            at++;
        }
        if (!text.startsWith(END, at)) {
            return offset;
        }
        while (at < text.length() && text.charAt(at) != '\n' && text.charAt(at) != '\r') {
            at++;
        }
        return at;
    }

    /**
     * Writes blanks over a part of a text and keeps its lines.
     *
     * @param text the text
     * @param from the start of the part
     * @param to the end of the part
     */
    private static void blank(@NotNull final char[] text, final int from, final int to) {
        for (int index = from; index < to; index++) {
            if (text[index] != '\n' && text[index] != '\r') {
                text[index] = ' ';
            }
        }
    }

    /**
     * What the line of a branch asks.
     *
     * @param text the condition as written, the same for {@code #ifdef} and {@code #ifndef}
     * @param holds whether the branch is taken when the condition holds
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Condition(@NotNull String text, boolean holds) {
    }
}
