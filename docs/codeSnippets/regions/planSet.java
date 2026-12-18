final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini", """
        #xini 1
        [server]
        port = 8080
        """.getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
final LoadKey load = LoadKey.of(found.resource());
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
        .build();
final PlanResult result = EditPlanner.builder(evaluator, load).build().planSet(
        XiniPath.of("server", "port"), XiniValue.of(9090), ChangeLog.empty());
return result.outcome() + " "
        + Objects.requireNonNull(result.change(), "planned change").spelling();
