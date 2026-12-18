final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"a\\tb\"");
return Objects.requireNonNull(decoded.value(), "decoded.value");
