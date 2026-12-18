final ClassifiedLiteral literal = LiteralClassifier.classify("0xFF_FF");
final XiniValue value = literal.value();
if (value == null) {
    throw new IllegalStateException("text");
}
return List.of(literal.kind(), value.type().name(), value.toJava(), literal.style().radix());
