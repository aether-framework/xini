final InferredValue inferred = CompositeExamples.infer("ports = [80, 443, 8080L]");
final XiniValue value = inferred.value();
if (value == null) {
    throw new IllegalStateException(inferred.status().name());
}
return List.of(value.type().name(), value.toJava());
