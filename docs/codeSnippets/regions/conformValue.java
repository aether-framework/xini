final Conformance conformed = LiteralClassifier.conform(
        ValueInference.inferBare("19.90", 0).value(), XiniType.DECIMAL);
final Conformance rejected = LiteralClassifier.conform(
        ValueInference.inferBare("5L", 0).value(), XiniType.INT);
return List.of(conformed.value().toJava(), rejected.outcome());
