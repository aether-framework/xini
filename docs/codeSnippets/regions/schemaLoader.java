final XiniKey<Integer> port = XiniKey.ofInt("server.port")
        .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
final XiniSchema schema = XiniSchema.of(port, XiniKey.ofString("server.host"));
final XiniLoadResult result = Xini.loader()
        .schema(schema)
        .unknownKeys(UnknownKeys.ERROR)
        .tryLoad(XiniSource.text("server.xini",
                "#xini 1\n[server]\nhost = localhost\nport = 8080\n"));
return result.config().get(port);
