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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Selects or refuses the source file used for one planned configuration change.
 *
 * <p>The planner invokes a policy once after language constraints and source writability checks that policies cannot
 * lift. A request contains no value and may safely be retained. Implementations define their own thread-safety.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=writePolicy :
 * return request -> request.path().equals(XiniPath.of("server", "port"))
 *         ? XiniWriteDecision.refuse("the host owns the server port")
 *         : XiniWriteDecision.proceed();
 * }
 * <!-- @formatter:on -->
 *
 * <p>A host callback may proceed with the planner-selected target, redirect a legal change to another loaded writable
 * file, or refuse with bounded host text. Redirecting removal or an override that would weaken {@code final},
 * {@code secret}, source precedence, or a computed key not marked {@code open} is refused by the planner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWriteRequest
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
@ApiStatus.Experimental
public interface XiniWritePolicy {

    /**
     * Decides whether and where one requested change should be written.
     *
     * @param request immutable value-free request
     * @return a non-null write decision
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws RuntimeException if the host policy cannot decide
     */
    @NotNull
    XiniWriteDecision decide(@NotNull final XiniWriteRequest request);

    /**
     * Returns the shared policy that writes to the defining or default file.
     *
     * @return the defining-file policy
     */
    @NotNull
    static XiniWritePolicy definingFile() {
        return BuiltInWritePolicy.DEFINING_FILE;
    }

    /**
     * Returns the shared policy that places inserts and safe overrides in the root file.
     *
     * @return the root-override policy
     */
    @NotNull
    static XiniWritePolicy rootOverride() {
        return BuiltInWritePolicy.ROOT_OVERRIDE;
    }

    /**
     * Returns the shared policy that permits persistent changes only to root-owned keys.
     *
     * @return the root-only policy
     */
    @NotNull
    static XiniWritePolicy rootOnly() {
        return BuiltInWritePolicy.ROOT_ONLY;
    }
}

/**
 * Implements the three stateless built-in write policies.
 *
 * <p>Constants are immutable and thread-safe. File comparison uses canonical resource identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum BuiltInWritePolicy implements XiniWritePolicy {

    /**
     * Uses the planner's defining or default target.
     */
    DEFINING_FILE("definingFile") {
        /**
         * Uses the planner-selected defining or default target.
         *
         * @param request immutable value-free request
         * @return the shared proceed decision
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public XiniWriteDecision decide(@NotNull final XiniWriteRequest request) {
            Objects.requireNonNull(request, "request");
            return XiniWriteDecision.proceed();
        }
    },

    /**
     * Redirects safe changes to the root.
     */
    ROOT_OVERRIDE("rootOverride") {
        /**
         * Redirects inserts and included-file updates to the graph root when legal.
         *
         * @param request immutable value-free request
         * @return root redirection, removal refusal, or proceed decision
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public XiniWriteDecision decide(@NotNull final XiniWriteRequest request) {
            Objects.requireNonNull(request, "request");
            final XiniFileImage root = request.files().getFirst();
            if (request.kind() == XiniWriteRequest.Kind.INSERT) {
                return XiniWriteDecision.writeTo(root);
            }
            if (request.kind() == XiniWriteRequest.Kind.REMOVE) {
                return containsOther(request, root)
                        ? XiniWriteDecision.refuse(
                        "a key an included file defines cannot be removed through the root")
                        : XiniWriteDecision.proceed();
            }
            final XiniFileImage defining = request.definingFile();
            return defining != null && !sameFile(defining, root)
                    ? XiniWriteDecision.writeTo(root) : XiniWriteDecision.proceed();
        }
    },

    /**
     * Rejects changes involving definitions in included files.
     */
    ROOT_ONLY("rootOnly") {
        /**
         * Permits changes only when every affected definition is owned by the graph root.
         *
         * @param request immutable value-free request
         * @return root insertion, refusal, or proceed decision
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public XiniWriteDecision decide(@NotNull final XiniWriteRequest request) {
            Objects.requireNonNull(request, "request");
            final XiniFileImage root = request.files().getFirst();
            if (request.kind() == XiniWriteRequest.Kind.INSERT) {
                return XiniWriteDecision.writeTo(root);
            }
            if (request.kind() == XiniWriteRequest.Kind.REMOVE) {
                return containsOther(request, root)
                        ? XiniWriteDecision.refuse("the key is defined in an included file")
                        : XiniWriteDecision.proceed();
            }
            final XiniFileImage defining = request.definingFile();
            return defining != null && !sameFile(defining, root)
                    ? XiniWriteDecision.refuse("the key is defined in an included file")
                    : XiniWriteDecision.proceed();
        }
    };

    /**
     * Stable policy name.
     */
    @NotNull
    private final String text;

    /**
     * Stores the stable policy name.
     *
     * @param text printable name
     * @throws NullPointerException if {@code text} is {@code null}
     */
    BuiltInWritePolicy(@NotNull final String text) {
        this.text = Objects.requireNonNull(text, "text");
    }

    /**
     * Reports whether any defining file differs from the root.
     *
     * @param request request whose definitions are inspected
     * @param root graph root file
     * @return whether an included file defines the key
     */
    private static boolean containsOther(@NotNull final XiniWriteRequest request,
                                         @NotNull final XiniFileImage root) {
        for (final XiniFileImage file : request.definingFiles()) {
            if (!sameFile(file, root)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compares file images by canonical resource identity.
     *
     * @param first first file
     * @param second second file
     * @return whether both identify the same graph file
     */
    private static boolean sameFile(@NotNull final XiniFileImage first, @NotNull final XiniFileImage second) {
        return first.resource().equals(second.resource());
    }

    /**
     * Returns the stable built-in name.
     *
     * @return policy name
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }
}
