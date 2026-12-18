final boolean alias = CheckType.builtIn("i32").equals(CheckType.INT);
final String list = CheckType.listOf(CheckType.INT).name();
final String optional = CheckType.optionalOf(CheckType.INT).name();
final String function = CheckType.functionOf(List.of(CheckType.INT), CheckType.STRING).name();
return List.of(alias, list, optional, function);
