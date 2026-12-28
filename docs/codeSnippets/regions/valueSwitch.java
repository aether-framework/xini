return switch (value) {
    case XiniValue.Bool(final boolean item, final String source) -> Boolean.toString(item);
    case XiniValue.Int(final BigInteger item, final XiniType type,
                       final boolean adaptable, final String source) -> item.toString();
    case XiniValue.Real item -> item.text();
    case XiniValue.Decimal item -> item.text();
    case XiniValue.Text item -> item.value();
    case XiniValue.DurationValue item -> item.text();
    case XiniValue.PeriodValue item -> item.text();
    case XiniValue.Size item -> item.text();
    case XiniValue.Quantity item -> item.text();
    case XiniValue.Temporal item -> item.text();
    case XiniValue.ListValue item -> item.text();
    case XiniValue.MapValue item -> item.text();
    case XiniValue.Struct item -> item.text();
    case XiniValue.Typed item -> item.value();
    case XiniValue.Script item -> item.text();
    case XiniValue.Secret item -> item.text();
    default -> value.text();
};
