final XiniQuantity grace = XiniQuantity.parse(ticks(), "1minute30sec");
final XiniQuantity wrongCase = XiniQuantity.tryParse(ticks(), "60T");
return List.of(grace.count(), wrongCase == null);
