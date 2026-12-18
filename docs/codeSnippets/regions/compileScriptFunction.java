final ClosureBackend backend = ClosureBackend.create(source);
final CompiledFunction compiled = backend.compileFunction(function);
return compiled;
