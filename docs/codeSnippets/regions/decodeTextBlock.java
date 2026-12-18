final String source = "\"\"\"\n    Welcome to\n      XINI \\\n    today\n    \"\"\"";
final DecodedString decoded = StringLiterals.decode(StringValueView.Form.TEXT_BLOCK, source);
return Objects.requireNonNull(decoded.value(), "decoded.value");
