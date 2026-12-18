final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini",
        "[server.http]\nport = 8080\n[server]\nhttp.host = \"x\"\n"
                .getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
final LoadKey key = LoadKey.of(found.resource());
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
        .build();
final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
return snapshot.hasSection(XiniPath.of("server")) + " "
        + snapshot.childSections(XiniPath.of("server"));
