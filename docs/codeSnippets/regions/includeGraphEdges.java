final SourceLoader decoder = XiniResolvers.decoder(
        StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
final ResourceResolver files = XiniResolvers.memory(Map.of(
        "app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8),
        "base.xini", "#xini 1\nname = base\n".getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot resources = XiniResolvers.snapshot(files);
final ResourceLookup.Found root = (ResourceLookup.Found) resources.resolve("app.xini", null);
final LoadKey key = LoadKey.of(root.resource());
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
        .build();
final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
final IncludeEdgeInfo edge = graph.edges().getFirst();
return edge.outcome() + " -> " + edge.target();
