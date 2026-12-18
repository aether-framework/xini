final XiniDocument document = XiniDocument.parse("app.xini",
        "#xini 1\n[server]\nread-only port = 8080\n");
final XiniDocument edited = XiniDocumentEditor.edit(document, editor -> {
    editor.setValue("server.port", 9090);
    editor.add("server.host", "example.org");
    editor.setComment("server.port", List.of("Port the server listens on."));
});
return edited.text();
