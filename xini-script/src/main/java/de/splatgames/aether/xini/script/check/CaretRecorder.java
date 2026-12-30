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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Collects what a checker knows at one position while it checks a body.
 *
 * <p>The checker hands over every type as it is at that moment. {@link #result()} resolves them after the body, because
 * a later statement may settle an earlier type; it also works when the check was given up half-way.
 *
 * <h2>Thread safety</h2>
 * The instance belongs to the thread of its checker and serves one body.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CheckEnvironment#withCaret(CaretRecorder)
 */
@ApiStatus.Experimental
public final class CaretRecorder {

    /**
     * Number of declarations that are looked at for the visible locals.
     */
    private static final int MAX_LOCALS = 1_000;

    /**
     * The name or literal at the caret.
     */
    @NotNull private final Span caret;
    /**
     * The expression or pattern that the caret writes, or {@code null}.
     */
    @Nullable private final Span value;
    /**
     * The field access or method call whose name the caret writes, or {@code null}.
     */
    @Nullable private final Span member;
    /**
     * The innermost call whose arguments contain the caret, or {@code null}.
     */
    @Nullable private final Span call;
    /**
     * Index of the argument in {@link #call}.
     */
    private final int argument;
    /**
     * Type solver of the checker, or {@code null} before a checker took the recorder.
     */
    @Nullable private Inference inference;
    /**
     * Locals of the checker.
     */
    @Nullable private LocalScopes scopes;
    /**
     * Effect rules of the checker.
     */
    @Nullable private EffectChecker effects;
    /**
     * Locals visible at the innermost visited node.
     */
    @NotNull private List<LocalScopes.Binding> locals = List.of();
    /**
     * Types of {@link #locals} when they were noted, in the same order.
     */
    @NotNull private List<Seen> types = List.of();
    /**
     * Whether each of {@link #locals} could be assigned when it was noted, in the same order.
     */
    @NotNull private List<Boolean> assignable = List.of();
    /**
     * Whether the innermost visited node may write keys.
     */
    private boolean mutating;
    /**
     * Type of the receiver.
     */
    @Nullable private Seen receiver;
    /**
     * Path of the section before the dot, or {@code null}.
     */
    @Nullable private XiniPath section;
    /**
     * Whether the receiver is a place that a method can change.
     */
    private boolean changeable;
    /**
     * Type that the position asks for.
     */
    @Nullable private Seen expected;
    /**
     * What the call calls.
     */
    @Nullable private CaretTypes.Callee callee;
    /**
     * Types of the type parameters of a built-in {@link #callee}, by name.
     */
    @NotNull private Map<String, Seen> bindings = Map.of();

    /**
     * Creates a recorder for one position. Every span is one of the checked tree.
     *
     * @param caret the name or literal at the caret
     * @param value the expression or pattern that the caret writes, or {@code null}
     * @param member the field access or method call whose name the caret writes, or {@code null}
     * @param call the innermost call whose arguments contain the caret, or {@code null}
     * @param argument index of the argument in {@code call}
     * @throws NullPointerException if {@code caret} is {@code null}
     */
    public CaretRecorder(@NotNull final Span caret, @Nullable final Span value, @Nullable final Span member,
                         @Nullable final Span call, final int argument) {
        this.caret = Objects.requireNonNull(caret, "caret");
        this.value = value;
        this.member = member;
        this.call = call;
        this.argument = argument;
    }

    /**
     * Takes the parts of the checker that the answers come from.
     *
     * @param solver the type solver
     * @param visible the locals
     * @param rules the effect rules
     * @throws NullPointerException if an argument is {@code null}
     */
    void attach(@NotNull final Inference solver, @NotNull final LocalScopes visible,
                @NotNull final EffectChecker rules) {
        this.inference = Objects.requireNonNull(solver, "solver");
        this.scopes = Objects.requireNonNull(visible, "visible");
        this.effects = Objects.requireNonNull(rules, "rules");
    }

    /**
     * Notes the surroundings when a node contains the caret. The innermost node is visited last and wins.
     *
     * @param span span of the visited expression or statement
     */
    void visit(@NotNull final Span span) {
        if (span.start() <= this.caret.start() && this.caret.end() <= span.end()) {
            this.locals = Objects.requireNonNull(this.scopes, "scopes").visible(MAX_LOCALS);
            this.assignable = this.locals.stream().map(this.scopes::isAssignable).toList();
            this.types = this.locals.stream().map(local -> this.seen(local.type())).toList();
            this.mutating = Objects.requireNonNull(this.effects, "effects").mayWrite();
            // the arguments before the caret are checked by now, and the unfinished one spoils what they have settled
            this.bindings = this.bindings.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                    binding -> new Seen(binding.getValue().type(),
                            Objects.requireNonNullElse(this.known(binding.getValue()), CheckType.ERROR))));
        }
    }

    /**
     * Notes the type that an expression should have, if the caret writes the expression.
     *
     * @param span span of the expression
     * @param wanted the expectation that flows in
     */
    void expected(@NotNull final Span span, @NotNull final Expectation<CheckType> wanted) {
        if (span.equals(this.value) && wanted instanceof final Expectation.Check<CheckType> check) {
            this.expected = this.seen(check.expected());
        }
    }

    /**
     * Notes the type of a receiver, if the caret writes the name behind it.
     *
     * @param span span of the field access or the method call
     * @param type type of the value before the dot
     * @param inPlace whether that value is a place that a method can change
     */
    void receiver(@NotNull final Span span, @NotNull final CheckType type, final boolean inPlace) {
        if (span.equals(this.member)) {
            this.changeable = inPlace;
            this.receiver = this.seen(type);
        }
    }

    /**
     * Notes what a call calls, if the caret is in its arguments.
     *
     * @param span span of the call
     * @param called what is called
     * @throws NullPointerException if {@code called} is {@code null} and the caret is in the call
     */
    void callee(@NotNull final Span span, @NotNull final CaretTypes.Callee called) {
        if (span.equals(this.call)) {
            this.callee = Objects.requireNonNull(called, "called");
            this.bindings = called instanceof final CaretTypes.Callee.Builtin builtin
                    ? builtin.types().entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                            binding -> this.seen(binding.getValue()))) : Map.of();
        }
    }

    /**
     * Notes that a section stands before the dot, if it is one.
     *
     * <p>The checker sees a path through sections as a whole, and an unfinished one names no key. So the caller, who
     * resolves the paths, tells it before the check; a value that the checker finds there replaces it.
     *
     * @param target what the path before the dot names, or {@code null}
     */
    public void before(@Nullable final ConfigurationTarget target) {
        if (target instanceof final ConfigurationTarget.Section named) {
            this.section = named.path();
            this.receiver = new Seen(CheckType.SECTION, CheckType.SECTION);
        }
    }

    /**
     * Resolves what was noted.
     *
     * @return the answer, with everything that was seen before the check ended
     */
    @NotNull
    public CaretTypes result() {
        final CaretTypes.Callee called = switch (this.callee) {
            case null -> null;
            case final CaretTypes.Callee.Value value ->
                    new CaretTypes.Callee.Value(value.name(), this.settled(value.type()));
            case final CaretTypes.Callee.Key key -> new CaretTypes.Callee.Key(key.key(), this.settled(key.type()));
            case final CaretTypes.Callee.Constructor constructor ->
                    new CaretTypes.Callee.Constructor(constructor.name(), this.settled(constructor.type()));
            case final CaretTypes.Callee.Builtin builtin ->
                    new CaretTypes.Callee.Builtin(builtin.signature(), this.bound());
            default -> this.callee;
        };
        final List<CaretTypes.Local> visible = new ArrayList<>(this.locals.size());
        for (int index = 0; index < this.locals.size(); index++) {
            final LocalScopes.Binding local = this.locals.get(index);
            final CheckType type = this.known(this.types.get(index));
            visible.add(new CaretTypes.Local(local.id().name(), type == null ? CheckType.ERROR : type,
                    local.parameter(), this.assignable.get(index)));
        }
        return new CaretTypes(this.known(this.receiver), this.section, this.changeable, this.known(this.expected),
                visible, called == null ? null : new CaretTypes.Call(called, this.argument), this.mutating);
    }

    /**
     * Resolves the type parameters of the called built-in function.
     *
     * @return the types by name, without those that are not known in full
     */
    @NotNull
    private Map<String, CheckType> bound() {
        final Map<String, CheckType> result = new HashMap<>();
        this.bindings.forEach((@NotNull final String name, @NotNull final Seen binding) -> {
            final CheckType type = this.known(binding);
            if (type != null && !type.hasError()) {
                result.put(name, type);
            }
        });
        return result;
    }

    /**
     * Keeps a type together with what is known of it now.
     *
     * @param type the type
     * @return both
     */
    @NotNull
    private Seen seen(@NotNull final CheckType type) {
        return new Seen(type, this.settled(type));
    }

    /**
     * Decides a noted type at the end of the body.
     *
     * <p>The unfinished name at the caret is a mistake to the checker, which gives up open types that meet a mistake.
     * What was known before that is the better answer then.
     *
     * @param seen the noted type, or {@code null}
     * @return the type, or {@code null} if it is unknown
     */
    @Nullable
    private CheckType known(@Nullable final Seen seen) {
        if (seen == null) {
            return null;
        }
        final CheckType last = this.settled(seen.type());
        final boolean lost = last.form() == CheckType.Form.ERROR || (last.hasError() && !seen.first().hasError());
        final CheckType result = lost ? seen.first() : last;
        return result.form() == CheckType.Form.ERROR ? null : result;
    }

    /**
     * Resolves a type and closes what is open in it: a literal takes its default type, everything else the error type.
     *
     * @param type the type
     * @return a type without variables
     */
    @NotNull
    private CheckType settled(@NotNull final CheckType type) {
        if (type.isResolved()) {
            return type;
        }
        final CheckType resolved = Objects.requireNonNull(this.inference, "inference").resolve(type);
        if (resolved.isResolved()) {
            return resolved;
        }
        return resolved.form() == CheckType.Form.VARIABLE ? this.closed(resolved)
                : resolved.withArguments(resolved.arguments().stream().map(this::closed).toList());
    }

    /**
     * Closes a type or an argument of a type.
     *
     * @param type the resolved type
     * @return the type itself without variables, the default of a literal, or the error type
     */
    @NotNull
    private CheckType closed(@NotNull final CheckType type) {
        if (type.isResolved()) {
            return type;
        }
        final CheckType literal = type.form() == CheckType.Form.VARIABLE
                ? Objects.requireNonNull(this.inference, "inference").literals().defaultType(type) : null;
        return literal == null ? CheckType.ERROR : literal;
    }

    /**
     * Keeps a type and what was known of it when it was noted.
     *
     * @param type the type, which later statements may settle
     * @param first the type without variables at that moment
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Seen(@NotNull CheckType type, @NotNull CheckType first) {
    }
}
