final XiniValue zip = XiniValue.of("007");
final XiniConversion.Outcome strict = XiniConversion.convert(zip, XiniType.INT);
final XiniConversion.Outcome lenient = XiniConversion.convertLenient(zip, XiniType.INT);
final XiniConversion.Outcome flag = XiniConversion.convertLenient(XiniValue.of(1), XiniType.BOOLEAN);
final XiniConversion.Outcome wait = XiniConversion.convertLenient(XiniValue.of("30S"), XiniType.DURATION);
return List.of(strict instanceof XiniConversion.Mismatch, lenient, flag, wait);
