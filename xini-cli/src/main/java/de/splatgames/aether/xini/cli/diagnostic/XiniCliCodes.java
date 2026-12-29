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

package de.splatgames.aether.xini.cli.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares the diagnostics of the {@code xini} command line.
 *
 * <p>Identifiers, severities, summaries and message templates are stable API. The dispatcher reports
 * {@link #UNKNOWN_COMMAND}, {@link #NO_COMMAND} and {@link #EXPLAIN_ARITY} before any file is read; their argument is
 * the text the user typed, truncated and with control characters replaced. {@code check} reports
 * {@link #UNKNOWN_ERROR_CODE} and {@link #UNKNOWN_WARNING_CODE} when the loader emits a code the command line has no
 * declaration for; such a diagnostic carries the loader's identifier and its already safe message, nothing else.
 * {@code format} reports {@link #NOT_FORMATTED} to {@link #WRITE_FAILED}; {@code export} reports
 * {@link #OUTPUT_COLLISION}, {@link #INPUT_IN_OUTPUT} and, for {@code --computed source} with {@code --format json},
 * {@link #BAD_OPTION_VALUE} before its driver starts; {@code migrate} reports {@link #BAD_OPTION_VALUE} and
 * {@link #ALREADY_XINI} to {@link #TARGET_IS_INPUT}. A file named in a message is shown relative to the working
 * directory, with control and format characters replaced.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants and declaration metadata are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniCliCodes implements CodeDeclaration {

    /**
     * Reports a first argument that names no command.
     */
    UNKNOWN_COMMAND(CodeSpec.of("XINI7100", Severity.ERROR,
            "the command line names an unknown command",
            "unknown command {command}; expected `check`, `explain`, `export`, `format` or `migrate`")),

    /**
     * Reports a command line without any argument.
     */
    NO_COMMAND(CodeSpec.of("XINI7101", Severity.ERROR,
            "the command line names no command",
            "no command given; run `xini --help`")),

    /**
     * Reports an {@code explain} command without exactly one code operand.
     */
    EXPLAIN_ARITY(CodeSpec.of("XINI7102", Severity.ERROR,
            "`explain` needs exactly one diagnostic code",
            "`explain` takes one diagnostic code, found {count}")),

    /**
     * Reports an error or internal error whose code the command line does not know.
     */
    UNKNOWN_ERROR_CODE(CodeSpec.of("XINI7103", Severity.ERROR,
            "the loader reported an error with an unknown code",
            "the loader reported {code}, which this command line does not know: {message}")),

    /**
     * Reports a warning or note whose code the command line does not know.
     */
    UNKNOWN_WARNING_CODE(CodeSpec.of("XINI7104", Severity.WARNING,
            "the loader reported a warning with an unknown code",
            "the loader reported {code}, which this command line does not know: {message}")),

    /**
     * Reports a file that {@code format --check} would change.
     */
    NOT_FORMATTED(CodeSpec.of("XINI7105", Severity.ERROR,
            "a file is not formatted",
            "{file} is not formatted")),

    /**
     * Reports an option the command does not know.
     */
    UNKNOWN_OPTION(CodeSpec.of("XINI7106", Severity.ERROR,
            "a command was given an unknown option",
            "unknown option {option} for {command}")),

    /**
     * Reports a command without the operand it needs.
     */
    MISSING_OPERAND(CodeSpec.of("XINI7107", Severity.ERROR,
            "a command was given no operand",
            "{command} needs {what}")),

    /**
     * Reports a file the command line cannot read; the reason never holds a path.
     */
    READ_FAILED(CodeSpec.of("XINI7108", Severity.ERROR,
            "a file cannot be read",
            "cannot read {file}: {reason}")),

    /**
     * Reports a file the command line cannot write; the reason never holds a path.
     */
    WRITE_FAILED(CodeSpec.of("XINI7109", Severity.ERROR,
            "a file cannot be written",
            "cannot write {file}: {reason}")),

    /**
     * Reports two units of one export run whose outputs would have the same name; the run writes nothing.
     */
    OUTPUT_COLLISION(CodeSpec.of("XINI7110", Severity.ERROR,
            "two units export to the same output",
            "{first} and {second} both export to {output}")),

    /**
     * Reports an option value outside the values the option accepts.
     */
    BAD_OPTION_VALUE(CodeSpec.of("XINI7111", Severity.ERROR,
            "an option has a value it does not accept",
            "option {option} does not accept {value}; expected {expected}")),

    /**
     * Reports an export input that lies in the output directory or would be overwritten through it; the run writes
     * nothing.
     */
    INPUT_IN_OUTPUT(CodeSpec.of("XINI7112", Severity.ERROR,
            "an export would write where it reads",
            "{input} is read by this export and lies in, or would be overwritten through, the output directory"
                    + " {directory}")),

    /**
     * Reports a migration input that already carries a level marker; nothing is written.
     */
    ALREADY_XINI(CodeSpec.of("XINI7150", Severity.ERROR,
            "the file to migrate already is a XINI-level file",
            "{file} already is a XINI-level file; nothing was written")),

    /**
     * Reports a migration input that does not load at INI level under the chosen profile; nothing is written.
     */
    NOT_INI(CodeSpec.of("XINI7151", Severity.ERROR,
            "the file to migrate does not load at INI level",
            "{file} does not load at INI level under profile {profile}; nothing was written")),

    /**
     * Reports a migration target that exists while {@code --force} was not given.
     */
    TARGET_EXISTS(CodeSpec.of("XINI7152", Severity.ERROR,
            "the migration target exists",
            "{file} exists; pass `--force` to replace it")),

    /**
     * Reports migrated text whose model differs from the input's; nothing is written.
     */
    MIGRATION_MISMATCH(CodeSpec.of("XINI7153", Severity.BUG,
            "the migrated text has a different model",
            "the migrated text differs from {file} at {path}; nothing was written")),

    /**
     * Reports a migration target that is the input itself, directly or through a link; nothing is written.
     *
     * @since 0.2.0
     */
    TARGET_IS_INPUT(CodeSpec.of("XINI7154", Severity.ERROR,
            "the migration target is the input",
            "{file} is the file that is being migrated; nothing was written"));

    /**
     * Immutable declaration metadata.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Optional lint metadata; command-line declarations are not configurable lints.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Stores one non-lint declaration.
     *
     * @param spec declaration metadata
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniCliCodes(@NotNull final CodeSpec spec) {
        this(spec, null);
    }

    /**
     * Stores declaration metadata and optional lint policy.
     *
     * @param spec declaration metadata
     * @param lint lint policy, or {@code null}
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    XiniCliCodes(@NotNull final CodeSpec spec, @Nullable final LintInfo lint) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.lint = lint;
    }

    /**
     * Returns immutable declaration metadata.
     *
     * @return configured specification
     */
    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    /**
     * Returns the single XINI code space.
     *
     * @return the shared XINI code space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return XiniCodeSpace.SPACE;
    }

    /**
     * Returns configurable lint policy.
     *
     * @return {@code null} for every command-line declaration
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Returns the stable wire identifier.
     *
     * @return configured identifier
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
