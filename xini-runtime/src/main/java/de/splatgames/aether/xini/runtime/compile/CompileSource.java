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

import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.value.ValueShapes;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies what a checked body only names: the bodies of functions and methods, the values of constants, and the
 * variants and field layouts of declared types.
 *
 * <p>The backend asks during compilation only, never while compiled code runs, and always while it holds its own lock.
 * One item may be requested more than once and must then have the same answer for the lifetime of the backend. An
 * exception thrown by the source ends the compilation that asked and reaches its caller unchanged.
 *
 * <h2>Thread safety</h2>
 * Calls from one backend never overlap. A source shared by several backends must be thread-safe.
 *
 * <p>While the source answers, every other compilation of that backend waits. An implementation may wait for other
 * threads, for example for a query one of them is computing, but never for a thread that needs the same backend to
 * finish: neither directly nor through a query whose provider compiles. The script checker needs no backend, so
 * demanding a checked function is safe. The initializer of a constant is compiled itself, so the value of a constant
 * must be known before anything that names the constant is compiled, never computed inside the answer. Calling the
 * backend from inside an answer is an {@link IllegalStateException}; a wait through another thread cannot be detected
 * and never ends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClosureBackend#create(CompileSource)
 */
@ApiStatus.Experimental
public interface CompileSource {

    /**
     * Returns the checked form of one script function.
     *
     * @param function accepted {@code fn} item
     * @return checked function without error nodes
     */
    @NotNull
    HirFunction function(@NotNull final XiniSymbol.Item function);

    /**
     * Returns the checked form of one method.
     *
     * @param method accepted method of a struct or an enum
     * @return checked method without error nodes, whose first parameter is the receiver
     */
    @NotNull
    HirMethod method(@NotNull final MethodRef method);

    /**
     * Returns the computed value of one constant.
     *
     * @param constant accepted {@code const} item
     * @return value of the declared type, or {@code null} for the absent value of an optional constant
     */
    @Nullable
    XiniValue constant(@NotNull final XiniSymbol.Item constant);

    /**
     * Returns the run-time value of one constant, if the source holds it in that form.
     *
     * <p>The backend asks this first and uses a value it gets as it is, without asking {@link #constant}. That is the
     * way to supply a constant whose type no configuration key can have, such as a tuple: the source evaluates the
     * initializer with {@link ClosureBackend#compileConstant} and keeps what {@link CompiledConstant#evaluate} returns.
     * A constant without such a value and with such a type is refused as an unsupported form.
     *
     * @param constant accepted {@code const} item
     * @return the value as compiled code holds a value of the constant's type, or {@code null} to ask
     *         {@link #constant} instead; by default {@code null}
     */
    @Nullable
    default Object constantCarrier(@NotNull final XiniSymbol.Item constant) {
        return null;
    }

    /**
     * Returns the name of one variant of an enum.
     *
     * @param declaration accepted {@code enum} item
     * @param variant number of the variant in its declaration, beginning with zero
     * @return name as declared
     */
    @NotNull
    String variantName(@NotNull final XiniSymbol.Item declaration, final int variant);

    /**
     * Returns the field layouts of the structs and enums the bodies use.
     *
     * @return immutable layout lookup, which compiled code keeps for the conversion of results
     */
    @NotNull
    VariantTypes variants();

    /**
     * Returns the field layouts for the values of one type.
     *
     * <p>The backend asks this for every value that crosses the border between compiled code and configuration values.
     * A configuration value carries the name of its declared type only. The type knows the declaration, so a source
     * whose files declare different types of one name answers by it. The answer covers the struct or enum that the type
     * is or contains, and the types of its fields through {@link VariantTypes#field}.
     *
     * @param type type of a key, a parameter, a result or a literal, which may be a list, a map or optional
     * @return immutable layout lookup, which compiled code keeps; by default {@link #variants()}
     * @since 0.2.0
     */
    @NotNull
    default VariantTypes variants(@NotNull final CheckType type) {
        return this.variants();
    }

    /**
     * Returns the declared signature of one host function, the {@code extern fn} a {@code host::name(..)} call names.
     *
     * <p>The compiled call converts its arguments and its result by this signature, and finds the implementation by
     * its name in the run that executes it. A source that does not answer leaves every host call unsupported: the
     * body that contains one is refused with an {@link UnsupportedFormException}.
     *
     * @param function accepted {@code extern fn} item
     * @return the signature of the declaration, or {@code null} when this source compiles no host calls
     */
    @Nullable
    default FunctionSignature externSignature(@NotNull final XiniSymbol.Item function) {
        return null;
    }

    /**
     * Returns the checked form of the function a key of a section defines, the {@code fn} a call such as
     * {@code self.helper(2)} names.
     *
     * <p>The source resolves the key as the load does: the definition of the given file for an {@code m::} read, else
     * the winning definition. The backend compiles the body once per definition, as it compiles an item function, and
     * the call runs it with a level and a step like the call of an item function. Its parameters are the first locals
     * of the body. A source that does not answer leaves every such call unsupported: the body that contains one is
     * refused with an {@link UnsupportedFormException}.
     *
     * @param key the key the call reads, with the defining file of an {@code m::} read
     * @return the checked function, whose type is a function type and whose body has no error node, or {@code null}
     *         when this source compiles no such call or the key is no function whose script runs; by default
     *         {@code null}
     */
    @Nullable
    default CheckedScript keyFunction(@NotNull final ConfigurationTarget.Key key) {
        return null;
    }

    /**
     * Returns the fields and modules of the declared types, which a value does not carry itself.
     *
     * <p>The backend asks while it compiles {@code to_string} or {@code type_name}, and keeps what it has read for all
     * of its compilations. A source that does not answer cannot compile these two methods.
     *
     * @return declarations of the load, the same for the whole life of a backend
     * @throws IllegalArgumentException if this source knows no declarations, which is the default
     * @since 0.2.0
     */
    @NotNull
    default ValueShapes shapes() {
        throw new IllegalArgumentException("the source does not describe the types of values");
    }
}
