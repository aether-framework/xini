final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nextra = true\n");
final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("port"));
final XiniResult<XiniSection> result = schema.validate(config.section("server"), UnknownKeys.WARN);
return result.codes();
