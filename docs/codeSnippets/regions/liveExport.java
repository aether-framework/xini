final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nsecret token = \"abc\"\n");
config.set("server.port", 9090);
final String json = config.snapshot().export(XiniExport.json());
final String xini = config.snapshot().export(
        XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL));
return List.of(json.contains("9090"), json.contains("abc"), Xini.parse(xini).getString("server.token"));
