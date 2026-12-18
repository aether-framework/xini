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


package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Changes the container a built-in method is called on, such as the list of {@code hosts.push("a")}.
 *
 * <p>Values never change, so a change builds a new container and the compiler stores it where the old one was. The
 * compiler owns everything around that: it evaluates the indexes of the path and the arguments, charges one step, reads
 * the variable as it is then, walks to the container, and calls the three methods in their order. Between
 * {@link #prepare} and {@link #apply} it charges the units of every container on the path at once; it builds the outer
 * containers anew after {@code apply} and stores the outermost one last. A trap anywhere leaves the variable as it
 * was.
 *
 * <p>A change holds no state of its own. One instance serves every run of its call site, also in parallel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinCode.OfChange
 */
@ApiStatus.Experimental
public interface ContainerChange {

    /**
     * Charges the steps of the change after the first and checks everything that can fail.
     *
     * <p>Nothing is built and no unit is charged here.
     *
     * @param context active execution context
     * @param container the container as the variable holds it now
     * @param arguments the arguments after the receiver, boxed as a list holds them
     * @param maxLength length limit of strings, lists and maps
     * @return {@code true} if the change is to be made, {@code false} if it changes nothing and nothing is charged
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap without a location if the change fails
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the steps are exhausted
     */
    boolean prepare(@NotNull final ExecutionContext context, @NotNull final Object container,
                    @NotNull final List<Object> arguments, final int maxLength);

    /**
     * Returns the allocation units of the new container, after {@link #prepare} has returned {@code true}.
     *
     * @param container the container as the variable holds it now
     * @param arguments the arguments after the receiver
     * @return units of the innermost container, at least one
     */
    long units(@NotNull final Object container, @NotNull final List<Object> arguments);

    /**
     * Builds the changed container, after its units have been charged.
     *
     * @param context active execution context
     * @param container the container as the variable holds it now, which stays as it is
     * @param arguments the arguments after the receiver
     * @param maxLength length limit of strings, lists and maps
     * @return the new container
     */
    @NotNull
    Object apply(@NotNull final ExecutionContext context, @NotNull final Object container,
                 @NotNull final List<Object> arguments, final int maxLength);
}
