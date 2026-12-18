final XiniSaveOptions options = XiniSaveOptions.defaults()
        .withConflict(XiniSaveOptions.Conflict.OVERWRITE)
        .withCommentRemoval(XiniSaveOptions.CommentRemoval.SAME_LINE)
        .withRetries(8);
return options.conflict() + " " + options.retries();
