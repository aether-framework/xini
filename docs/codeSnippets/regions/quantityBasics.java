final XiniQuantity grace = XiniQuantity.of(ticks(), 1_800);
final String text = grace.text();
final long seconds = grace.toUnit("sec");
final String unit = grace.unit().name();
final long payday = XiniQuantity.of(ticks(), 10, "minute").count();
return List.of(text, seconds, unit, payday);
