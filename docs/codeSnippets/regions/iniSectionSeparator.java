final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(Map.of("legacy.ini",
        "[server.http]\nport = 9090\n".getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("legacy.ini", null);
final LoadKey key = LoadKey.of(found.resource());
final XiniLoadOptions options = XiniLoadOptions.of(resources).withIniSectionSeparator('.');
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, key, options)
        .build();
final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
return snapshot.contains(XiniPath.of("server", "http", "port"));
