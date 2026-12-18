final XiniFormatOptions options = XiniFormatOptions.builder()
        .indentBranches(true)
        .build();
final XiniFormatResult result = XiniFormatter.create(options).format(SourceUnit.standalone(
        SourceText.of("app.xini", "#xini 1\n#if DEBUG\nlevel=\"debug\"\n#endif\n")));
return result.text();
