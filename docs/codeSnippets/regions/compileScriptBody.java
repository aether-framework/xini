final ClosureBackend backend = ClosureBackend.create(source);
final CompiledScript script = backend.compileBody(body, "server.port", false, false);
return script;
