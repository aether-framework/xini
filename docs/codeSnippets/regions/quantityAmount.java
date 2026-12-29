final XiniQuantity.Amount grace = XiniQuantity.parse(ticks(), "1.5minute").amount();
return List.of(grace.value().toPlainString(), grace.unit());
