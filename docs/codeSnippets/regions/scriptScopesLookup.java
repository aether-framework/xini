final ScriptScopes scopes = evaluator.get(XiniScriptQueries.SCOPES, load);
final ScriptScopes.Lookup lookup = scopes.resolve(file, "Env", XiniNamespace.TYPE);
return lookup.resolution();
