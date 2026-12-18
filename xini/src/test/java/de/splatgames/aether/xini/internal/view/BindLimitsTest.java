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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins binding depth, diagnostic and stack bounds on input-shaped record trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindLimitsTest {

    @Test
    void sixtyFourRecordFramesSucceedAndSixtyFiveFail() {
        final XiniConfig atLimit = config(chain(64));
        final XiniConfig beyondLimit = config(chain(65));
        final Node root = atLimit.section("node").bind(Node.class);
        final XiniResult<Node> failed = beyondLimit.section("node").tryBind(Node.class);
        assertAll(
                () -> assertThat(length(root)).isEqualTo(64),
                () -> assertThat(failed.codes()).containsExactly("XINI5057"),
                () -> assertThat(failed.render()).contains("64"));
    }

    @Test
    void aRecordCodecConsumesOneOfTheBindingDepthFrames() {
        final BindOptions options = BindOptions.defaults().withCodec(Node.class, XiniCodecs.recordOf(Node.class));
        final XiniResult<CodecRoot> atLimit = config(chain(63)).tryBind(CodecRoot.class, options);
        final XiniResult<CodecRoot> beyondLimit = config(chain(64)).tryBind(CodecRoot.class, options);
        assertAll(
                () -> assertThat(atLimit.valueOrThrow().node()).isNotNull(),
                () -> assertThat(beyondLimit.codes()).containsExactly("XINI5057"));
    }

    @Test
    @DisplayName("bounds section binds re-entered through codecs")
    void reentrantSectionBindsShareTheDepthBound() throws InterruptedException {
        final BindOptions[] options = {null};
        final XiniCodec<Wrapper> codec = XiniCodec.readOnly(
                section -> new Wrapper(section.bind(ReentrantNode.class, options[0])));
        options[0] = BindOptions.defaults().withCodec(Wrapper.class, codec);
        final XiniConfig config = config(chain(400));
        final Throwable[] observed = {null};
        final Thread thread = new Thread(null, () -> {
            try {
                config.section("node").bind(ReentrantNode.class, options[0]);
            } catch (final Throwable failure) {
                observed[0] = failure;
            }
        }, "xini-reentrant-binding-depth", 512L * 1_024L);
        thread.start();
        thread.join(60_000L);
        assertAll(
                () -> assertThat(thread.isAlive()).as("binding thread completed before timeout").isFalse(),
                () -> assertThat(observed[0]).isInstanceOf(XiniBindException.class),
                () -> assertThat(((XiniBindException) observed[0]).code()).isEqualTo("XINI5057"));
    }

    @Test
    void deepBindingCompletesOnABoundedSmallStackThread() throws InterruptedException {
        final XiniConfig config = config(chain(65));
        final Throwable[] observed = {null};
        final Thread thread = new Thread(null, () -> {
            try {
                config.section("node").bind(Node.class);
            } catch (final Throwable failure) {
                observed[0] = failure;
            }
        }, "xini-binding-depth", 512L * 1_024L);
        thread.start();
        thread.join(60_000L);
        assertAll(
                () -> assertThat(thread.isAlive()).as("binding thread completed before timeout").isFalse(),
                () -> assertThat(observed[0]).isInstanceOf(XiniBindException.class),
                () -> assertThat(((XiniBindException) observed[0]).code()).isEqualTo("XINI5057"));
    }

    @Test
    void treatsAComponentCandidateBeyondThePathLimitAsAbsent() {
        final StringBuilder source = new StringBuilder("#xini 1\n[");
        XiniPath path = XiniPath.root();
        for (int index = 0; index < 1_024; index++) {
            if (index > 0) {
                source.append('.');
            }
            source.append('s');
            path = path.child("s");
        }
        source.append("]\n");
        final SnapshotView snapshot = TextModeStates.pathDepth("path-limit.xini", source.toString(), 1_024);
        final XiniResult<Required> result = new LiveConfig(snapshot.state()).section(path).tryBind(Required.class);
        assertThat(result.codes()).containsExactly("XINI5051");
    }

    @Test
    void aggregateProblemsAreCappedByTheFacadeReportPolicy() {
        final StringBuilder source = new StringBuilder("#xini 1\n[root]\n");
        for (int index = 0; index < 150; index++) {
            source.append("[root.items.n").append(index).append("]\n");
        }
        final XiniResult<Many> result = Xini.parse(source.toString()).section("root").tryBind(Many.class);
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).hasSize(101),
                () -> assertThat(result.codes().subList(0, 100)).allMatch("XINI5051"::equals),
                () -> assertThat(result.codes().getLast()).isEqualTo("XINI5010"),
                () -> assertThat(result.render().length()).isLessThanOrEqualTo(8_192));
    }

    @NotNull
    private static XiniConfig config(@NotNull final String source) {
        final SnapshotView snapshot = TextModeStates.pathDepth("deep.xini", source, 128);
        return new LiveConfig(snapshot.state());
    }

    @NotNull
    private static String chain(final int frames) {
        final StringBuilder source = new StringBuilder("#xini 1\n");
        final StringBuilder path = new StringBuilder("node");
        for (int index = 0; index < frames; index++) {
            source.append('[').append(path).append("]\nname = n").append(index).append('\n');
            path.append(".child");
        }
        return source.toString();
    }

    private static int length(@NotNull final Node root) {
        int result = 0;
        Node current = root;
        while (current != null) {
            result++;
            current = current.child().orElse(null);
        }
        return result;
    }

    /**
     * Recursive record fixture.
     *
     * @param name node name
     * @param child optional child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Node(@NotNull String name, @NotNull Optional<Node> child) {
    }

    /**
     * Root fixture whose node component decodes through a record codec.
     *
     * @param node codec-decoded node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CodecRoot(@NotNull Node node) {
    }

    /**
     * Recursively binds every child through a codec that re-enters the facade.
     *
     * @param name required scalar
     * @param child optional codec-backed child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReentrantNode(@NotNull String name, @NotNull Optional<Wrapper> child) {
    }

    /**
     * Wraps the recursively rebound record.
     *
     * @param node nested record
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Wrapper(@NotNull ReentrantNode node) {
    }

    /**
     * Record-map aggregate fixture.
     *
     * @param items child records
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Many(@NotNull Map<String, Required> items) {
    }

    /**
     * One required component per aggregate child.
     *
     * @param value required value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Required(int value) {
    }
}
