final XiniQuantity grace = XiniQuantity.parse(ticks(), "1.5minute");
final BigDecimal amount = grace.amount();
final String unit = grace.amountUnit().name();
return List.of(amount.toPlainString(), unit);
