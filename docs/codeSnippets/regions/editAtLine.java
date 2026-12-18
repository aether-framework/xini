return XiniDocumentEditor.edit(document, editor ->
        editor.atLine(6).setLiteral("server.port", "9090"));
