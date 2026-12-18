final XiniKind constant = XiniKind.of(kind);
return constant == null ? "foreign" : switch (constant) {
    case READ_ONLY, VOLATILE -> "modifier";
    default -> "other";
};
