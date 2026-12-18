final FunctionResultType value = FunctionResultType.of(XiniType.LONG);
final FunctionResultType unit = FunctionResultType.unit();
final FunctionResultType result = FunctionResultType.resultOf(XiniType.LONG, XiniType.STRING);
final FunctionResultType unitResult = FunctionResultType.unitResultOf(XiniType.STRING);
return List.of(value.name(), unit.name(), result.name(), unitResult.name());
