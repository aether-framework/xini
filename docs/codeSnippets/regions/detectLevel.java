final SourceText text = SourceText.of("settings.ini", "#xini 1\n[server]\n");
final LevelDetection detection = XiniLanguage.detectLevel(text, null, "settings.ini");
return detection.level() + " " + detection.reason();
