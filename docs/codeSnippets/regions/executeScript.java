try (InProcessExecutor executor = InProcessExecutor.create(program)) {
    final ExecutionRequest request = ExecutionRequest.evaluate(key)
            .withLimits(ScriptLimits.strict());
    return executor.execute(request).single();
}
