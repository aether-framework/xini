final byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a', '\r', '\n'};
final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 64);
final LoadResult.Loaded decoded = (LoadResult.Loaded) decoder.decode("mem:/a.xini", bytes);
final XiniFileImage image = XiniFileImage.ofBytes(
        ResourceId.parse("mem:/a.xini"), OriginKind.MEMORY, bytes, decoded);
return List.of(image.charset().name(), image.bomLength(), image.lineEnding(), image.isReproducible());
