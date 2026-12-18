final XiniSchema schema = XiniSchema.of(
        XiniKey.ofString("server.host"),
        XiniKey.ofInt("server.port").withDefault(8080)
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535"));
return schema.toTemplate();
