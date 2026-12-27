final XiniValue list = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
final XiniValue script = new XiniValue.Script(ScriptText.of(" self.base * 2 ", "app.xini", 4, 12));
final XiniValue secret = XiniValue.secret(XiniValue.of("hunter2"));
return List.of(XiniValue.of(50).toString(), list.toString(), secret.toString(), script.toString());
