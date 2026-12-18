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

package de.splatgames.aether.xini.bind;

import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Presents one configuration value, section, or composite element to a codec.
 *
 * <p>A path may be both a value and a section. {@link #isValue()} identifies whether {@link #value()} is available;
 * {@link #section()} remains available whenever keys lie below the path. A list or map element is a value node but
 * never
 * a section. A secret key exposes its masked {@link XiniValue.Secret} wrapper through {@link #value()}; a codec calls
 * {@link #revealedValue()} when its typed result needs the payload, because binding is one of the ways the clear value
 * of a secret leaves the library.
 *
 * <p>Nodes are immutable snapshots of one binding state and remain valid after the binding call returns. They do not
 * execute computed values; reading one reports {@code XINI5004} in every effective script mode until computed-value
 * evaluation is available.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodec
 */
@ApiStatus.NonExtendable
public interface XiniNode {

    /**
     * Reports whether the node has a stored value.
     *
     * @return {@code true} for a valued key, computed key, list element, or map element
     */
    boolean isValue();

    /**
     * Returns the stored immutable value while preserving secret masking.
     *
     * @return stored value or secret wrapper
     * @throws XiniDecodeException if the node is only a section
     * @throws XiniScriptDeniedException with {@code XINI5004} if the key is computed
     */
    @NotNull
    XiniValue value();

    /**
     * Returns the stored immutable value with the payload of a secret revealed.
     *
     * <p>This is the binding path for a codec that decodes a {@code secret} key into its typed result. The codec is
     * then responsible for the clear value: it must not put it into an exception message, a log or a
     * {@code toString}. Every value that is not secret is returned as {@link #value()} returns it. A codec must not
     * keep a node, or the revealed value of one, past the end of its decode call.
     *
     * @return stored value, with a secret's payload instead of its mask
     * @throws XiniDecodeException if the node is only a section
     * @throws XiniScriptDeniedException with {@code XINI5004} if the key is computed
     */
    @NotNull
    XiniValue revealedValue();

    /**
     * Returns the section view rooted at the node path.
     *
     * @return immutable section view over the captured state
     * @throws XiniDecodeException if the node is a composite element or a value without keys below it
     */
    @NotNull
    XiniSection section();

    /**
     * Returns the absolute path of the key or owning composite value.
     *
     * @return normalized absolute path
     */
    @NotNull
    XiniPath path();
}
