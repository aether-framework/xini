final XiniLoadResult result = Xini.tryLoad(file);
return result.hasErrors() ? result.render(XiniRender.plain().withMaxDiagnostics(3)) : "";
