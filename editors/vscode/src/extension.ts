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

import {
    CancellationToken,
    CodeAction,
    CodeLens,
    commands,
    ExtensionContext,
    ExtensionMode,
    EventEmitter,
    languages,
    Location,
    Position,
    Selection,
    TextDocument,
    Uri,
    window,
    workspace
} from 'vscode';
import {
    LanguageClient,
    LanguageClientOptions,
    ServerOptions
} from 'vscode-languageclient/node';

import { DOCUMENT_SELECTOR, LIBRARY_SCHEME, SendRequest, libraryText } from './library';
import { OVERRIDES_REQUEST, OverrideLens, announcesOverrides, bundled, overrideLenses } from './overrides';
import {
    LANGUAGE_ID,
    configurationString,
    locateServer,
    probeJava,
    realEnvironment,
    ServerSettings
} from './server';
import { selectedPart } from './selection';

/** Milliseconds without a change after which the overrides of a document are asked for. */
const OVERRIDES_PAUSE = 1_000;

/**
 * Milliseconds without a change after which the overrides of every document are asked for again. It is shorter than the
 * pause before a request, so that the refresh replaces a waiting request instead of ending one that is already sent.
 */
const REFRESH_PAUSE = 500;

/** Command behind a quick fix whose made-up value is selected; it is not offered to the user. */
const SELECT_COMMAND = `${LANGUAGE_ID}.selectValue`;

/** Active language client, retained so extension deactivation can stop it cleanly. */
let client: LanguageClient | undefined;

/**
 * Shows the texts of the XINI library and starts the language server.
 *
 * The texts are registered before the server starts, so that one restored from the last session waits for the server
 * instead of failing.
 *
 * @param context extension installation path and disposal registrations
 */
export async function activate(context: ExtensionContext): Promise<void> {
    context.subscriptions.push(commands.registerCommand(SELECT_COMMAND, selectValue));
    const starting = startServer(context);
    registerLibraryTexts(context, starting);
    await starting;
    registerOverrides(context);
}

/** Lets a quick fix whose kind names a made-up value select that value once its edit is applied. */
function selectAfter(uri: Uri, action: object): void {
    if (!(action instanceof CodeAction)) {
        return;
    }
    const part = selectedPart(action.kind?.value);
    const edit = action.edit?.get(uri)[0];
    if (part !== undefined && edit !== undefined) {
        action.command = {
            title: action.title,
            command: SELECT_COMMAND,
            arguments: [uri, edit.range.start, part.start, part.length]
        };
    }
}

/** Selects a part of the text that an edit inserted at a position. */
function selectValue(uri: Uri, at: Position, start: number, length: number): void {
    const editor = window.activeTextEditor;
    if (editor?.document.uri.toString() !== uri.toString()) {
        return;
    }
    const from = editor.document.offsetAt(at) + start;
    editor.selection = new Selection(editor.document.positionAt(from), editor.document.positionAt(from + length));
}

/**
 * Shows above a key how many occurrences it overrides and how many override it, when the running server can tell.
 *
 * VS Code asks again after every change and cancels the earlier call, so a request is only sent after a pause. A change
 * of any XINI document or file of the workspace asks for the others again, because they may include it.
 *
 * @param context disposal registrations
 */
function registerOverrides(context: ExtensionContext): void {
    const activeClient = client;
    if (activeClient === undefined || !announcesOverrides(activeClient.initializeResult?.capabilities)) {
        return;
    }
    const changed = new EventEmitter<void>();
    const shown = new Map<string, readonly OverrideLens[]>();
    const refresh = bundled(() => changed.fire(), (run) => setTimeout(run, REFRESH_PAUSE), clearTimeout);
    const files = workspace.createFileSystemWatcher('**/*.{xini,ini}');
    const provideCodeLenses = async (document: TextDocument, token: CancellationToken): Promise<CodeLens[]> => {
        const parameters = {
            textDocument: { uri: activeClient.code2ProtocolConverter.asUri(document.uri) }
        };
        const lenses = await overrideLenses(
            () => new Promise((resolve) => setTimeout(resolve, OVERRIDES_PAUSE)),
            () => token.isCancellationRequested || !activeClient.isRunning(),
            () => activeClient.sendRequest<unknown>(OVERRIDES_REQUEST, parameters, token),
            shown.get(document.uri.toString())
        );
        if (lenses !== undefined) {
            shown.set(document.uri.toString(), lenses);
        }
        const convert = activeClient.protocol2CodeConverter;
        return (lenses ?? []).map((lens) => {
            const range = convert.asRange(lens.range);
            const targets = lens.targets.map(
                (target) => new Location(convert.asUri(target.uri), convert.asRange(target.range)));
            return new CodeLens(range, {
                title: lens.title,
                // Jumps to a single place and lists several.
                command: 'editor.action.goToLocations',
                arguments: [document.uri, range.start, targets, 'peek']
            });
        });
    };
    context.subscriptions.push(
        changed,
        languages.registerCodeLensProvider({ scheme: 'file', language: LANGUAGE_ID }, {
            onDidChangeCodeLenses: changed.event,
            provideCodeLenses
        }),
        files,
        files.onDidCreate(refresh.touch),
        files.onDidChange(refresh.touch),
        files.onDidDelete(refresh.touch),
        workspace.onDidChangeTextDocument((event) => {
            if (event.document.languageId === LANGUAGE_ID && event.contentChanges.length > 0) {
                refresh.touch();
            }
        }),
        // A closed document may have held text that was never saved.
        workspace.onDidCloseTextDocument((document) => {
            if (document.languageId === LANGUAGE_ID) {
                shown.delete(document.uri.toString());
                refresh.touch();
            }
        }),
        refresh
    );
}

/**
 * Opens library addresses as XINI documents, which VS Code never lets the user change.
 *
 * The language is set when a document opens, because its address has no file extension; a failure to set it is ignored.
 * The client selects the scheme, so the server answers colours, hovers and definitions for the document.
 *
 * @param context disposal registrations
 * @param starting completes once the server runs or has failed to start
 */
function registerLibraryTexts(context: ExtensionContext, starting: Promise<void>): void {
    const connect = async (): Promise<SendRequest | undefined> => {
        await starting;
        const activeClient = client;
        return activeClient !== undefined && activeClient.isRunning()
            ? (method, parameters): Promise<unknown> => activeClient.sendRequest<unknown>(method, parameters)
            : undefined;
    };
    const setLanguage = (document: TextDocument): void => {
        if (document.uri.scheme === LIBRARY_SCHEME && document.languageId !== LANGUAGE_ID) {
            languages.setTextDocumentLanguage(document, LANGUAGE_ID).then(undefined, () => undefined);
        }
    };
    const changed = new EventEmitter<Uri>();
    context.subscriptions.push(
        changed,
        workspace.registerTextDocumentContentProvider(LIBRARY_SCHEME, {
            onDidChange: changed.event,
            provideTextDocumentContent: (uri: Uri): Promise<string> => libraryText(uri.toString(), connect)
        }),
        workspace.onDidOpenTextDocument(setLanguage)
    );
    workspace.textDocuments.forEach(setLanguage);
    // A text shown before the server ran holds a notice, so it is asked for again once the server runs.
    void starting.then(() => {
        if (client !== undefined && client.isRunning()) {
            workspace.textDocuments
                .filter((document) => document.uri.scheme === LIBRARY_SCHEME)
                .forEach((document) => changed.fire(document.uri));
        }
    });
}

/**
 * Starts the XINI language server for saved and untitled XINI documents and the texts of the library.
 * Location and configuration failures leave the grammar active and offer settings; connection failures retain the client's
 * single connection error.
 *
 * @param context extension installation path and disposal registrations
 */
async function startServer(context: ExtensionContext): Promise<void> {
    const configuration = workspace.getConfiguration(LANGUAGE_ID);
    const javaHome = configurationString(configuration.get<unknown>('server.javaHome', ''));
    const configuredJar = configurationString(configuration.get<unknown>('server.jar', ''));
    const mistakes: string[] = [];
    if (configuredJar === undefined) {
        mistakes.push('xini.server.jar must be a string.');
    }
    if (javaHome === undefined) {
        mistakes.push('xini.server.javaHome must be a string.');
    }
    if (configuredJar === undefined || javaHome === undefined) {
        reportStartFailure(mistakes.join(' '));
        return;
    }
    const settings: ServerSettings = {
        javaHome,
        jar: configuredJar
    };
    const development = context.extensionMode !== ExtensionMode.Production;
    const located = locateServer(settings, realEnvironment(context.extensionPath, development));
    if (!located.ok) {
        reportStartFailure(located.message);
        return;
    }
    const jar = { path: located.jar };

    const java = await probeJava(located.java);
    if (!java.ok) {
        reportStartFailure(java.message);
        return;
    }

    const serverOptions: ServerOptions = {
        command: java.path,
        args: ['-jar', jar.path, '--stdio']
    };
    const clientOptions: LanguageClientOptions = {
        documentSelector: DOCUMENT_SELECTOR,
        // The server reads its settings, such as those of the inlay hints, from this section alone.
        synchronize: { configurationSection: LANGUAGE_ID },
        middleware: {
            provideCodeActions: async (document, range, actionContext, token, next) => {
                const actions = await next(document, range, actionContext, token);
                actions?.forEach((action) => selectAfter(document.uri, action));
                return actions;
            }
        }
    };
    const startedClient = new LanguageClient(
        LANGUAGE_ID,
        'XINI Language Server',
        serverOptions,
        clientOptions
    );
    client = startedClient;
    try {
        await startedClient.start();
        context.subscriptions.push(startedClient);
    } catch {
        if (client === startedClient) {
            client = undefined;
        }
    }
}

/**
 * Stops a running language client during extension deactivation.
 * A client is registered for disposal only after startup succeeds because `stop` rejects outside the running state.
 *
 * @returns completion of an orderly client stop, or `undefined` when no client is running
 */
export function deactivate(): Thenable<void> | undefined {
    const activeClient = client;
    client = undefined;
    return activeClient !== undefined && activeClient.isRunning() ? activeClient.stop() : undefined;
}

/** Reports a server startup failure and offers the relevant settings search. */
function reportStartFailure(message: string): void {
    void window.showErrorMessage(
        `XINI language server not started. ${message}`,
        'Open Settings'
    ).then((selection) => {
        if (selection === 'Open Settings') {
            return commands.executeCommand('workbench.action.openSettings', `${LANGUAGE_ID}.server`);
        }
        return undefined;
    });
}
