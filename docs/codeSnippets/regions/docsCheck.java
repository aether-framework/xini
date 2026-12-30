final XiniLoadResult result = Xini.loader()
        .checkDocumentation(true)                  // off by default
        .tryLoad(file);
final List<String> report = new ArrayList<>();
for (final XiniDiagnostic problem : result.diagnostics()) {
    report.add(problem.severity() + " " + problem.code()
            + " " + problem.line() + ":" + problem.column());
}
return report;
