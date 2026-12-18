final long wrapped = Conversions.wrapToInteger(IntegerKind.I32, 300L, IntegerKind.U8);
final long saturated = Conversions.saturateToInteger(IntegerKind.I32, 300L, IntegerKind.U8);
final boolean fits = Conversions.fitsInteger(IntegerKind.I32, 300L, IntegerKind.U8);
return wrapped + " " + saturated + " " + fits;
