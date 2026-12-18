final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 1_048_576L);
final ResourceResolver files = XiniResolvers.memory(Map.of(
        "app.xini", "#xini 1\n[server]\nport = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.chain(List.of(files)));
final ResourceLookup lookup = snapshot.resolve("app.xini", null);
if (lookup instanceof final ResourceLookup.Found found) {
    final FileRead read = XiniResolvers.read(snapshot, found.resource());
    return switch (read) {
        case FileRead.Loaded loaded -> loaded.image().contentHash().hex();
        case FileRead.Failed failed -> failed.problem().detail();
    };
}
return "not found";
