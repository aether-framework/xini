final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini", """
        #xini 1
        #define PORT 8080
        port: int = ${PORT}
        """.getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
final LoadKey load = LoadKey.of(found.resource());
final FileKey file = new FileKey(load, load.root());
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
        .build();
final FileEntries entries = evaluator.get(XiniModelQueries.FILE_ENTRIES, file);
final Declaration declaration = entries.find(XiniPath.of("port")).getFirst();
return Objects.requireNonNull(entries.symbolReference(declaration), "symbol reference").name()
        + " " + declaration.value();
