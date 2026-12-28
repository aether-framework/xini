final XiniConfig config = Xini.parse("#xini 1\n[app]\nport = 8080\nextra = 1\n[plugin]\nx = 1\n");
final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("app.port")).scope("app");
return schema.validate(config, UnknownKeys.WARN).codes(); // only app.extra: XINI5063
