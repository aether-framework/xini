final XiniType type = XiniType.listOf(XiniType.INT);
final XiniValue model = new XiniValue.ListValue(
        List.of(XiniValue.of(1), XiniValue.of(2), XiniValue.of(3)), type, null);
final XiniList list = (XiniList) Values.fromModel(model, type, VariantTypes.NONE);
return list.size() + " " + list.weight();
