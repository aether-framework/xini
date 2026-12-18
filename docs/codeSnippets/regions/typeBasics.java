final boolean alias = XiniType.builtIn("i32") == XiniType.INT;
final String list = XiniType.listOf(XiniType.INT).name();
final String optional = XiniType.INT.optional().name();
final String map = XiniType.mapOf(XiniType.listOf(XiniType.LONG)).name();
return List.of(alias, list, optional, map);
