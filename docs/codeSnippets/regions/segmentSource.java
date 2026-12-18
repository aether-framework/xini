final String source = PathSegment.of("file.name").toString();
final boolean bare = PathSegment.of("server").isBare();
final String comparisonKey = PathSegment.of("max-threads").confusableKey();
return List.of(source, bare, comparisonKey);
