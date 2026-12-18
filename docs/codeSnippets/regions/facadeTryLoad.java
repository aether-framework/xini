final XiniLoadResult result = Xini.tryLoad(file);
if (result.hasErrors()) {
    return result.codes();
}
return List.of(result.config().getString("general.name"));
