final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(SourceText.of("app.xini",
        """
        #xini 1
        #scripts allow
        [db]
        port: int = 5432
        check valid = self.port>0&&self.port<65536
        """)));
return result.text();
