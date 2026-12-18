final ContentHash hash = ContentHash.of("configuration".getBytes(StandardCharsets.UTF_8));
final String hex = hash.hex();
return ContentHash.parse(hex).equals(hash);
