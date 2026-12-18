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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Enforces validated normal form and routes absolute requests inside one load.
 *
 * <p>Shape and platform denials are decided before a resolver member is called. Relative requests preserve ordinary
 * resolver behavior, while absolute requests skip XINI sources that cannot name file-system locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IncludeRouting {

    /**
     * Reason returned when a valid request has not been normalized by its caller.
     */
    public static final String NOT_NORMAL = "include request is not in normal form";

    /**
     * Reason returned for a request with the reserved prefix {@code xini:}.
     */
    public static final String RESERVED_SCHEME = "the prefix xini: is reserved";

    /**
     * Reason returned for a drive request on a host file system without drives.
     */
    public static final String NO_DRIVES = "drive letters exist only on Windows file systems";

    /**
     * Reason returned when a rooted request has no drive to inherit.
     */
    public static final String NO_DRIVE = "this path names no drive";

    /**
     * Reason returned when no eligible source has a granted file-system root.
     */
    public static final String NO_ROOT = "no file-system root is granted";

    /**
     * Prevents construction of the routing container.
     *
     * @throws AssertionError always
     */
    private IncludeRouting() {
        throw new AssertionError("no instances");
    }

    /**
     * Validates and routes one include request whose including resource is known.
     *
     * @param wrapped the resolver or chain of the load
     * @param request the request, required to be in accepted normal form
     * @param base the including resource identity
     * @param drives whether the host file system has drive letters
     * @return the resolver answer or a validation or routing refusal
     * @throws NullPointerException if a reference argument is {@code null} or a resolver returns {@code null}
     */
    @NotNull
    public static ResourceLookup resolve(@NotNull final ResourceResolver wrapped,
                                         @NotNull final String request,
                                         @NotNull final ResourceId base,
                                         final boolean drives) {
        Objects.requireNonNull(wrapped, "wrapped");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(base, "base");
        if (isReservedScheme(request)) {
            return new ResourceLookup.Invalid(RESERVED_SCHEME);
        }
        final IncludePathCheck check = IncludePathScanner.scan(request);
        if (check instanceof final IncludePathCheck.Rejected rejected) {
            return new ResourceLookup.Invalid(rejected.reason());
        }
        final IncludePathCheck.Accepted accepted = (IncludePathCheck.Accepted) check;
        if (!request.equals(accepted.request())) {
            return new ResourceLookup.Invalid(NOT_NORMAL);
        }
        if (accepted.form() == IncludePathCheck.Form.RELATIVE) {
            return checkedResolve(wrapped, request, base);
        }
        if (accepted.form() == IncludePathCheck.Form.DRIVE && !drives) {
            return new ResourceLookup.Denied(NO_DRIVES);
        }
        if (accepted.form() == IncludePathCheck.Form.ROOTED && drives && !"file".equals(base.scheme())) {
            return new ResourceLookup.Denied(NO_DRIVE);
        }
        if (wrapped instanceof final ChainResolver chain) {
            return chain.resolveAbsolute(request, base);
        }
        if (wrapped instanceof final SourceResolver source && !source.source().answersAbsolute()) {
            return new ResourceLookup.Denied(NO_ROOT);
        }
        return checkedResolve(wrapped, request, base);
    }

    /**
     * Delegates while enforcing the resolver's non-null result contract.
     *
     * @param resolver the member to call
     * @param request the validated request
     * @param base the including identity
     * @return the member's non-null answer
     * @throws NullPointerException if the member returns {@code null}
     */
    @NotNull
    private static ResourceLookup checkedResolve(@NotNull final ResourceResolver resolver,
                                                 @NotNull final String request,
                                                 @NotNull final ResourceId base) {
        return Objects.requireNonNull(resolver.resolve(request, base), "resolver returned null from resolve(...)");
    }

    /**
     * Reports whether an include target starts with the reserved prefix {@code xini:}.
     *
     * <p>The scheme is matched in ASCII and without regard to case. The include audit of xini-script applies the
     * same rule with a copy of its own, because this helper is internal to this module; keep the two in step.
     *
     * @param written the decoded include text
     * @return {@code true} when the text starts with the reserved prefix
     * @throws NullPointerException if {@code written} is {@code null}
     */
    public static boolean isReservedScheme(@NotNull final String written) {
        Objects.requireNonNull(written, "written");
        if (written.length() < 5 || written.charAt(4) != ':') {
            return false;
        }
        final String scheme = "xini";
        for (int index = 0; index < scheme.length(); index++) {
            final char c = written.charAt(index);
            final char lower = c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
            if (lower != scheme.charAt(index)) {
                return false;
            }
        }
        return true;
    }
}
