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
    commands,
    ExtensionContext,
    ExtensionMode,
    EventEmitter,
    languages,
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

import { LIBRARY_SCHEME, SendRequest, libraryText } from './library';
import {
    LANGUAGE_ID,
    configurationString,
    locateServer,
    probeJava,
    realEnvironment,
    ServerSettings
} from './server';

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
    const starting = startServer(context);
    registerLibraryTexts(context, starting);
    await starting;
}

/**
 * Opens library addresses as XINI documents, which VS Code never lets the user change.
 *
 * The language is set when a document opens. A failure to set it is ignored, because the address has no file
 * extension. The client does not select the scheme, so the server is asked for the text and nothing else, and the
 * grammar alone colours it.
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
 * Starts the XINI language server for saved and untitled XINI documents.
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
        documentSelector: [
            { scheme: 'file', language: LANGUAGE_ID },
            { scheme: 'untitled', language: LANGUAGE_ID }
        ]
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
