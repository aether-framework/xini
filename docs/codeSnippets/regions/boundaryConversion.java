final XiniType type = XiniType.INT.optional();
final XiniVariant value = (XiniVariant) Values.fromModel(
        XiniValue.of(5), type, VariantTypes.NONE);
return value.name() + " " + value.field(0);
