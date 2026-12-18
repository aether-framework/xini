if (config.isComputed("limit")) {
    final ScriptText text = config.getScriptText("limit");
    return text.line() + ":" + text.column() + " " + text.source();
}
return config.getString("limit");
