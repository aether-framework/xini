final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(
        Map.of("app.ini", "[server]\nport = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
if (!(resources.resolve("app.ini", null) instanceof final ResourceLookup.Found found)) {
    return "not found";
}
final LoadKey key = LoadKey.of(found.resource());
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
        .build();
final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
final ResolvedEntry port = snapshot.find(XiniPath.of("server", "port"));
return port == null || port.value() == null ? "absent" : port.value().text();
