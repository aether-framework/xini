final ClassifiedLiteral literal = LiteralClassifier.classify("10mb");
final LiteralFinding finding = literal.findings().getFirst();
return List.of(literal.isText(), finding.kind(), finding.subject(), finding.detail());
