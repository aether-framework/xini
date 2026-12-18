final XiniValue port = XiniValue.of(8080);
final XiniConversion.Outcome asLong = XiniConversion.convert(port, XiniType.LONG);
final XiniConversion.Outcome asByte = XiniConversion.convert(port, XiniType.sized(8, false));
final XiniConversion.Outcome asFlag = XiniConversion.convert(port, XiniType.BOOLEAN);
return List.of(asLong, asByte instanceof XiniConversion.OutOfRange, asFlag instanceof XiniConversion.Mismatch);
