final SectionPath section = SectionPath.of(XiniPath.parse("server"));
final XiniPath relative = XiniPath.parse("http.port");
final boolean admitted = section.admits(relative, 32);
final XiniPath absolute = section.key(relative);
return List.of(admitted, section.contains(absolute), section.ancestors());
