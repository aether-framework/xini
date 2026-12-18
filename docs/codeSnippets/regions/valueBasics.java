final XiniValue integer = XiniValue.of(8080);
final XiniValue text = XiniValue.of("demo");
final XiniValue list = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
return List.of(integer.kind(), text.type(), list.text(), list.toJava());
