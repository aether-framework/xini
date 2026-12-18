final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
        List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
        List.of(XiniUnit.of("minute", 1_200), XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
return List.of(ticks.findUnit("sec").factor(), ticks.baseType(), ticks.equals(reordered));
