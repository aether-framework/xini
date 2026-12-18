final XiniLoadResult result = Xini.loader()
        .schema(SCHEMA)
        .unknownKeys(UnknownKeys.ERROR)
        .tryLoad(file);
if (result.hasErrors()) {
    final List<String> report = new ArrayList<>();
    for (final XiniDiagnostic problem : result.diagnostics()) {   // all three problems, one run
        report.add(problem.code() + " " + problem.line() + ":" + problem.column());
    }
    return report;
}
