final InferredValue inferred = CompositeExamples.infer("tags = [alpha, \"b\"]");
final ValueFinding finding = inferred.findings().getFirst();
return List.of(inferred.status(), finding.kind(), finding.start(), finding.end());
