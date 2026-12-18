final IntegerType u8 = IntegerType.of(IntegerKind.U8);
final boolean fits = Integers.addFits(u8, 250L, 10L);
final long complemented = Integers.not(IntegerKind.U8, 0L);
final int unsignedOrder = Integers.compare(IntegerKind.U64, -1L, 1L);
return fits + " " + complemented + " " + unsignedOrder;
