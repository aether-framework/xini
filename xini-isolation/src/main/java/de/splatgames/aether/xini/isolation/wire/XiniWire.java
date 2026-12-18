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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonPointer;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Defines version 1 of the bounded XINI isolation wire protocol.
 *
 * <p>Requests and responses are exact-schema JSON objects. Payload numbers use canonical decimal strings while indices,
 * the version and diagnostic indices use JSON integers. A path is an array of segment strings. Collections and strings
 * are bounded before allocation or iteration, and all decoder failures contain only fixed reasons plus member names and
 * decimal array positions.
 *
 * <p>A value is {@code {"secret":b,"types":[T...],"nodes":[N...]}}. Its type table is dependency-first and its node
 * table is post-order. Every child index points backward, every non-root node is referenced exactly once, and the last
 * node is the unreferenced root. This flat shape keeps transport JSON depth constant. A secret value crosses this
 * boundary unmasked because the worker must evaluate it and typed host APIs must recover the result; the root flag
 * preserves protection. No error, diagnostic, pointer, string form or secret hash produced here carries payload data.
 * A secret trapped outcome is redacted before transport. An outcome's secret flag may make a host result more
 * restrictive and must never make host-classified secret data public.
 *
 * <p>Type entries use kinds {@code builtin}, {@code named}, {@code quantity}, {@code list}, {@code map} and
 * {@code optional}. Quantity entries contain their canonical declaring resource. Node kinds mirror complete
 * {@link de.splatgames.aether.xini.model.value.XiniValue} data carriers; script and nested secret nodes have no wire
 * representation. Request overlays and outcome read sets are strictly ascending paths. The codecs reject unknown
 * members, aliases, duplicate types, shared nodes and non-canonical numeric spellings.
 *
 * <h2>Thread safety</h2>
 * The codec singletons are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniWire {

    /**
     * Current exact wire-format version.
     */
    public static final int VERSION = 1;

    /**
     * Greatest expanded node count of one wire value.
     */
    public static final int MAX_VALUE_NODES = 4_194_304;

    /**
     * Greatest distinct type-entry count of one wire value.
     */
    public static final int MAX_VALUE_TYPES = 65_536;

    /**
     * Greatest sum of the nesting depths of all type entries in one wire value.
     *
     * <p>The bound limits eagerly constructed names of composite model types while preserving the individual model
     * type-depth limit.
     */
    static final int MAX_VALUE_TYPE_DEPTH_SUM = 1_048_576;

    /**
     * Greatest UTF-16 length of one preserved source lexeme.
     */
    public static final int MAX_LEXEME_CHARS = 65_536;

    /**
     * Greatest signed decimal integer payload length: one sign plus the model's 4,096-digit conversion bound.
     */
    public static final int MAX_NUMBER_CHARS = 4_097;

    /**
     * Greatest number of source files in one request or quantity catalog.
     */
    public static final int MAX_FILES = 65_536;

    /**
     * Greatest number of loader settings in one request.
     */
    public static final int MAX_SETTINGS = 65_536;

    /**
     * Stateless request codec.
     */
    @NotNull
    public static final JsonCodec<WorkerRequest> REQUEST = new RequestCodec();

    /**
     * Stateless response codec.
     */
    @NotNull
    public static final JsonCodec<WorkerResponse> RESPONSE = new ResponseCodec();

    /**
     * Stateless structurally validating value codec.
     */
    @NotNull
    public static final JsonCodec<WireValue> VALUE = new ValueCodec();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private XiniWire() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts a payload-safe decode failure into a stable XINI diagnostic.
     *
     * <p>A pointer whose last segment is {@code version} reports a compatibility mismatch. Every other failure reports
     * malformed input with both its fixed reason and RFC 6901 pointer. No source span exists for a decoded JSON tree.
     *
     * @param failure wire decode failure
     * @return structured stable-code diagnostic
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    public static Diagnostic diagnostic(@NotNull final JsonDecodeException failure) {
        Objects.requireNonNull(failure, "failure");
        final JsonPointer path = failure.path();
        final List<String> segments = path.segments();
        if (!segments.isEmpty() && segments.getLast().equals("version")) {
            return Diagnostic.builder(XiniIsolationCodes.VERSION_MISMATCH,
                    XiniIsolationCodes.VERSION_MISMATCH.message(Arg.text("reason", failure.reason()))).build();
        }
        return Diagnostic.builder(XiniIsolationCodes.MALFORMED_MESSAGE,
                XiniIsolationCodes.MALFORMED_MESSAGE.message(
                        Arg.text("reason", failure.reason()), Arg.text("pointer", path.toString()))).build();
    }
}
