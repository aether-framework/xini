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


package de.splatgames.aether.xini.cli.internal;

import org.jetbrains.annotations.NotNull;

/**
 * Holds the dispatcher's help text.
 *
 * <p>The text names the commands only; the options of {@code check} are the driver's and are listed by
 * {@code xini check --help}, so they cannot drift from what the driver accepts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Usage {

    /**
     * Help text with a final line feed and LF line endings.
     */
    @NotNull
    private static final String TEXT = """
            Usage: xini <command> [options] [operands]

            Commands:
              check <files or directories>   check .xini and .ini files and report their diagnostics
              explain <code>                 print the explanation of a XINI or Aether Nodes diagnostic code
              export --format json|xini -o <dir> <files or directories>
                                             write each file's values as JSON or as one flattened XINI file
              format <files or directories>  format .xini files in place; --check only reports them
              migrate [--profile ini-1|windows|configparser] <file>
                                             rewrite an INI file as a XINI-level file with the same values

            Other forms:
              xini --help, xini -h, xini help   print this text
              xini --version                    print the version
              xini --explain <code>             the same as explain <code>

            migrate does not read standard input; `-` is a usage error.
            An export writes below its output directory and removes the outputs earlier runs recorded in that
            directory and this run no longer writes, so give each export its own directory. A computed key fails
            its file with XINI4100 unless --omit-computed or --computed omit leaves it out; --computed source
            fails it with XINI4102, because the command line grants no script.

            Options follow the command. Run `xini check --help` or `xini export --help` for the options
            of check and export, among them
            --root <dir>, below which includes resolve; it defaults to the working directory. A file outside
            the root loads with the directory operand it was found in as root, or with the working directory
            when it was named as a file. A file named outside the working directory is refused (AN0824); name the
            directory it lies in instead.
            Exit status, the same for every command: 0 success, 1 the command's findings (errors for check and
            export, a file that would change for format --check, a refusal for migrate, a known code without
            explanation text for explain), 2 usage, no file found or an operand the command does not take, such
            as a file outside the working directory or a named pipe, 3 a file is missing or cannot be read or
            written, which wins over 2, 4 internal error, 5 a file has errors, does not load or is refused by the
            formatter (format and migrate), 130 cancelled. `xini <command> --help` names the statuses of each
            command.
            """;

    /**
     * Help text of {@code xini explain}.
     */
    @NotNull
    private static final String EXPLAIN_TEXT = """
            Usage: xini explain <code>
                   xini --explain <code>

            Prints the explanation of one diagnostic code: a XINI code such as XINI0001 or an Aether Nodes code
            such as AN0891. The identifier is matched without regard to ASCII case.
            Exit status: 0 explained, 1 a known code without explanation text, 2 an unknown code or a wrong count
            of arguments, 4 internal error.
            """;

    /**
     * Help text of {@code xini format}.
     */
    @NotNull
    private static final String FORMAT_TEXT = """
            Usage: xini format [--check] <files or directories>

            Formats .xini files in place. Directories expand to the .xini and .ini files below them, the same
            files that check sees. INI-level files are kept byte for byte. A file with a syntax error, or one the
            formatter refuses, is reported with its first error and left as it is. A byte-order mark, the charset
            and the line endings of a file are kept. Nothing is printed when every file is formatted.

            The layout is not stable before XINI 1.0: any 0.x release may change it, so pin the XINI version
            that runs format --check in CI. The layout becomes stable with 1.0.

            Options:
              --check      write nothing; report every file that formatting would change
              --help, -h   print this text
              --           treat every following argument as a file

            Exit status: 0 formatted, 1 a file would change, 2 usage, no file found or an operand that is outside
            the working directory or not a regular file, 3 a file is missing or cannot be read or written, which
            wins over 2, 4 internal error, 5 a file has a syntax error, does not load or is refused by the
            formatter, and its first error is printed, 130 cancelled.
            """;

    /**
     * Help text of {@code xini migrate}.
     */
    @NotNull
    private static final String MIGRATE_TEXT = """
            Usage: xini migrate [--profile ini-1|windows|configparser] [-o <file>] [--force] <file>

            Rewrites one INI file as a XINI-level file with the same sections, keys and values, read under the
            profile the file was written for. The result is written beside the input with .ini replaced by
            .xini (.xini by .migrated.xini), never over the input, as UTF-8 with the line endings of the input.
            Values that XINI would read differently are quoted, and lines the profile ignores become comments.
            Nothing is written when the file already is a XINI-level file, does not load at INI level or the
            result would differ.

            Options:
              --profile <profile>   ini-1 (the default), windows or configparser
              -o, --output <file>   write to this file instead; `-o -` writes to standard output
              --force               replace an existing target
              --option=value        an option takes its value after a space or after =
              --help, -h            print this text
              --                    treat the following argument as the file

            Exit status: 0 migrated, 1 refused, 2 usage, also a directory or a named pipe as the file, 3 the file
            is missing or a file cannot be read or written, 4 internal error, 5 the file does not load at INI
            level, 130 cancelled.
            """;

    /**
     * Exit status line that ends the driver's help of {@code xini check} and {@code xini export}.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String DRIVER_STATUS = """
            Exit status: 0 clean, 1 errors, or a warning under --werror, 2 usage, no file found or an operand that
            is outside the working directory or not a regular file, 3 missing or unreadable input, which wins
            over 2, 4 internal error, 130 cancelled.
            """;

    /**
     * Prevents construction of the static text holder.
     *
     * @throws AssertionError always
     */
    private Usage() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the help text.
     *
     * @return multi-line help text ending in a line feed
     */
    @NotNull
    public static String text() {
        return TEXT;
    }

    /**
     * Returns the help text of {@code xini explain}.
     *
     * @return multi-line help text ending in a line feed
     */
    @NotNull
    public static String explainText() {
        return EXPLAIN_TEXT;
    }

    /**
     * Returns the help text of {@code xini format}.
     *
     * @return multi-line help text ending in a line feed
     */
    @NotNull
    public static String formatText() {
        return FORMAT_TEXT;
    }

    /**
     * Returns the exit status line that follows the driver's help of {@code xini check} and {@code xini export}.
     *
     * @return one paragraph ending in a line feed
     * @since 0.2.0
     */
    @NotNull
    public static String driverStatusText() {
        return DRIVER_STATUS;
    }

    /**
     * Returns the help text of {@code xini migrate}.
     *
     * @return multi-line help text ending in a line feed
     */
    @NotNull
    public static String migrateText() {
        return MIGRATE_TEXT;
    }
}
