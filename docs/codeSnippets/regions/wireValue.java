final XiniValue value = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
final WireValue wire = WireValue.encode(value, QuantityCatalog.empty());
return wire.resolve(QuantityCatalog.empty()).equals(value);   // true
