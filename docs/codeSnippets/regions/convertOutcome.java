return switch (XiniConversion.convert(value, XiniType.INT)) {
    case XiniConversion.Converted(final Object result) -> "value " + result;
    case XiniConversion.Mismatch mismatch -> mismatch.found().name() + " is not " + mismatch.requested().name();
    case XiniConversion.OutOfRange range -> "does not fit " + range.requested().name();
    case XiniConversion.Unparsable text -> "not readable as " + text.requested().name();
};
