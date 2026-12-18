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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Compiles and runs script text and hand-built trees for the tests of the closure compiler.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CompileSupport {

    /**
     * Location given to hand-built nodes.
     */
    @NotNull
    static final Span SPAN = Span.of(0, 3, 7);

    /**
     * Length limit of {@link #ENVIRONMENT}.
     */
    static final int MAX_LENGTH = 131_072;

    /**
     * Environment without any readable path, whose root section holds the one key {@code a} with the value 5 for
     * the methods of a section.
     */
    @NotNull
    static final ScriptEnvironment ENVIRONMENT = new ScriptEnvironment() {
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            throw new AssertionError("no compiled form reads a path");
        }

        /**
         * Returns the counter of active levels, a fresh one for every body because no read evaluates another body.
         *
         * @return a new counter
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return new ActiveLevels();
        }

        @Override
        public int maxLength() {
            return MAX_LENGTH;
        }

        @NotNull
        @Override
        public List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            return section.isRoot() ? List.of("a") : List.of();
        }

        @NotNull
        @Override
        public List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            return List.of();
        }

        @Override
        public boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            return path.toString().equals("a");
        }

        @Nullable
        @Override
        public XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            return this.has(context, path) ? XiniValue.of(5) : null;
        }
    };

    /**
     * Prevents construction of the helper.
     */
    private CompileSupport() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks the body of a function without parameters.
     *
     * @param declarations further items of the script block
     * @param type result type as written in source
     * @param body text between the braces
     * @return the checked body and the text it stands in
     */
    @NotNull
    static Checked check(@NotNull final String declarations, @NotNull final String type, @NotNull final String body) {
        final Program program = Program.of(declarations + "\nfn t() -> " + type + " {\n" + body + "\n}");
        return new Checked(program.text(), program.body("t"));
    }

    /**
     * Runs the body of a function without parameters.
     *
     * @param type result type as written in source
     * @param body text between the braces
     * @return the result as {@link #show(XiniValue)} writes it, or the id of the trap
     */
    @NotNull
    static String run(@NotNull final String type, @NotNull final String body) {
        return outcome(check("", type, body).body());
    }

    /**
     * Runs a hand-built expression as the only content of a body.
     *
     * @param tail tail expression
     * @return the result as {@link #show(XiniValue)} writes it, or the id of the trap
     */
    @NotNull
    static String run(@NotNull final HirExpr tail) {
        return outcome(body(List.of(), tail, tail.type()));
    }

    /**
     * Runs a checked body.
     *
     * @param body checked body
     * @return the result as {@link #show(XiniValue)} writes it, or the id of the trap
     */
    @NotNull
    static String outcome(@NotNull final CheckedBody body) {
        final CompiledScript script = compile(body);
        try {
            return show(script.evaluate(ExecutionContext.create(), ENVIRONMENT));
        } catch (final XiniTrap trap) {
            return trap.code().id();
        }
    }

    /**
     * Runs a body that must trap.
     *
     * @param body checked body
     * @return the trap
     */
    @NotNull
    static XiniTrap trap(@NotNull final CheckedBody body) {
        return assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> compile(body).evaluate(ExecutionContext.create(), ENVIRONMENT))
                .actual();
    }

    /**
     * Compiles a checked body that names no item.
     *
     * @param body checked body
     * @return the compiled script
     */
    @NotNull
    static CompiledScript compile(@NotNull final CheckedBody body) {
        return ClosureBackend.create(source(Map.of())).compileBody(body, "server.port", false, false);
    }

    /**
     * Wraps hand-built nodes in a body.
     *
     * @param statements statements
     * @param tail tail expression, or {@code null}
     * @param type type of the block
     * @return the body, without a list of locals
     */
    @NotNull
    static CheckedBody body(@NotNull final List<HirStmt> statements, @Nullable final HirExpr tail,
                            @NotNull final CheckType type) {
        return new CheckedBody(new HirExpr.Block(statements, tail, type, SPAN), List.of());
    }

    /**
     * Creates a source that knows constants only.
     *
     * @param constants values by constant name
     * @return the source
     */
    @NotNull
    static CompileSource source(@NotNull final Map<String, XiniValue> constants) {
        return new CompileSource() {
            @NotNull
            @Override
            public HirFunction function(@NotNull final XiniSymbol.Item function) {
                throw new AssertionError("no compiled form names a function");
            }

            @NotNull
            @Override
            public HirMethod method(@NotNull final MethodRef method) {
                throw new AssertionError("no compiled form names a method");
            }

            @Nullable
            @Override
            public XiniValue constant(@NotNull final XiniSymbol.Item constant) {
                return constants.get(constant.name().text());
            }

            @NotNull
            @Override
            public String variantName(@NotNull final XiniSymbol.Item declaration, final int variant) {
                throw new AssertionError("no compiled form names a variant");
            }

            @NotNull
            @Override
            public VariantTypes variants() {
                return VariantTypes.NONE;
            }
        };
    }

    /**
     * Writes a scalar result as plain text.
     *
     * @param value result, or {@code null}
     * @return digits, {@code Double.toString} text, the text itself, or {@code ()} for {@code null}
     */
    @NotNull
    static String show(@Nullable final XiniValue value) {
        return switch (value) {
            case null -> "()";
            case final XiniValue.Int integer -> integer.value().toString();
            case final XiniValue.Real real -> Double.toString(real.value());
            case final XiniValue.Bool bool -> Boolean.toString(bool.value());
            case final XiniValue.Text text -> text.value();
            case final XiniValue.DurationValue duration -> duration.value().toString();
            case final XiniValue.Size size -> size.bytes().toString();
            default -> throw new AssertionError("no scalar result: " + value.kind());
        };
    }

    /**
     * A checked body and the text of its file.
     *
     * @param text whole file
     * @param body checked body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Checked(@NotNull String text, @NotNull CheckedBody body) {

        /**
         * Returns the source text a location covers.
         *
         * @param span location, or {@code null}
         * @return covered text
         */
        @NotNull
        String at(@Nullable final Span span) {
            final Span location = Objects.requireNonNull(span, "span");
            return this.text.substring(location.start(), location.end());
        }
    }
}
