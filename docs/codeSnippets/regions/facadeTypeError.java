try {
    Xini.parse("#xini 1\nport = \"8080\"\n").getInt("port");
    return "unexpected";
} catch (final XiniTypeException exception) {
    return exception.code() + ": " + exception.expected() + " from " + exception.found();
}
