final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini",
        "#xini 1\n#if PROFILE == \"prod\"\nport = 8080\n#else\nport = 9090\n#endif\n"
                .getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
final LoadKey load = LoadKey.of(found.resource());
final FileKey key = new FileKey(load, load.root());
final XiniSymbols symbols = XiniSymbols.builder().define("PROFILE", "prod").build();
final XiniLoadOptions options = XiniLoadOptions.of(resources).withSymbols(symbols);
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, load, options)
        .build();
final ActiveItems active = evaluator.get(XiniModelQueries.ACTIVE_ITEMS, key);
return active.inactiveRanges().size() + ":" + active.symbols().isDefined("PROFILE");
