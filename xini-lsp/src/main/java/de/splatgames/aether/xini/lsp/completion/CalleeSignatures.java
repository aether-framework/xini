/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.ModuleDoors;
import de.splatgames.aether.xini.lsp.internal.DocLinks;
import de.splatgames.aether.xini.lsp.internal.LibraryMarkdown;
import de.splatgames.aether.xini.lsp.internal.StrangerMarkdown;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.SignatureType;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes the signature of a called function as a script declares it.
 *
 * <p>The label of a parameter is its name and type, or its type alone where the declaration names none. A receiver is
 * shown in front of the parameters and is none of them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CalleeSignatures {

    /**
     * The caret in the call.
     */
    @NotNull
    private final LoadedCaret at;

    /**
     * Creates the writer for one caret.
     *
     * @param at the caret in the call
     * @throws NullPointerException if {@code at} is {@code null}
     */
    CalleeSignatures(@NotNull final LoadedCaret at) {
        this.at = Objects.requireNonNull(at, "at");
    }

    /**
     * Writes the signature of a callee.
     *
     * @param callee the callee
     * @return the signature, or {@code null} when the callee is no function or its declaration is not known
     */
    @Nullable
    Signature of(@NotNull final CaretTypes.Callee callee) {
        return switch (callee) {
            case final CaretTypes.Callee.Item function -> this.item(function.item());
            case final CaretTypes.Callee.Method method -> this.method(method.owner(), method.name());
            case final CaretTypes.Callee.Variant variant -> this.variant(variant.owner(), variant.name());
            case final CaretTypes.Callee.Builtin function -> builtin(function.signature(), function.types(),
                    documentation(function.signature().declaration()));
            case final CaretTypes.Callee.Constructor constructor -> constructor(constructor);
            case final CaretTypes.Callee.Capability capability -> capability(capability.function());
            case final CaretTypes.Callee.Key key -> this.key(key);
            case final CaretTypes.Callee.Value value -> value.type().form() == CheckType.Form.FUNCTION
                    ? signature(value.name() + ": fn(", unnamed(value.type()), value.type().arguments().getLast(), null)
                    : null;
        };
    }

    /**
     * Writes the signature of a declared function on one line.
     *
     * @param item the function
     * @param signature its signature
     * @return the text that signature help shows for a call of it
     */
    @NotNull
    static String text(@NotNull final XiniSymbol.Item item, @NotNull final FunctionSignature signature) {
        return declared(prefix(item), signature, false, null).label();
    }

    /**
     * Writes the signature of a method or an associated function on one line.
     *
     * @param method the method
     * @return the text that signature help shows for a call of it
     */
    @NotNull
    static String text(@NotNull final TypeTable.MethodType method) {
        return declared("", method.signature(), method.hasSelf(), null).label();
    }

    /**
     * Writes the signature of a built-in function or method on one line.
     *
     * @param function the function
     * @param types what its type parameters stand for, as far as that is known
     * @return the text that signature help shows for a call of it
     */
    @NotNull
    static String text(@NotNull final BuiltinSignature function, @NotNull final Map<String, CheckType> types) {
        return builtin(function, types, null).label();
    }

    /**
     * Writes the signature of a function of a capability on one line.
     *
     * @param function the function
     * @return the text that signature help shows for a call of it
     */
    @NotNull
    static String text(@NotNull final CapabilityFunction function) {
        return capability(function).label();
    }

    /**
     * Returns the words in front of a declared function.
     *
     * @param item the function
     * @return {@code extern} with a blank for a function of the host, or an empty text
     */
    @NotNull
    private static String prefix(@NotNull final XiniSymbol.Item item) {
        return item.kind() == ItemKind.EXTERN_FN ? "extern " : "";
    }

    /**
     * Writes the signature of a function in a script block.
     *
     * @param item the function
     * @return the signature, or {@code null} without one
     */
    @Nullable
    private Signature item(@NotNull final XiniSymbol.Item item) {
        final FunctionSignature signature = this.types().signature(item);
        if (signature == null) {
            return null;
        }
        Span name = null;
        for (final ScriptItems.Declaration declaration
                : this.at.of(XiniScriptQueries.SCRIPT_ITEMS, item.file()).declarations()) {
            if (declaration.symbol().equals(item)) {
                name = declaration.nameSpan();
            }
        }
        return declared(prefix(item), signature, false,
                name == null ? null : ItemTexts.documentation(this.at.load(), item.file(), name));
    }

    /**
     * Writes the signature of a method or an associated function.
     *
     * @param owner the type that declares it
     * @param name its name
     * @return the signature, or {@code null} without one
     */
    @Nullable
    private Signature method(@NotNull final XiniSymbol.Item owner, @NotNull final String name) {
        final TypeTable.MethodType type = this.types().method(owner, name);
        if (type == null) {
            return null;
        }
        final String ownerName = ItemTexts.nameOf(this.at.load(), owner);
        if (ownerName == null) {
            return declared("", type.signature(), type.hasSelf(), null);
        }
        // an impl block in another file of the module may declare the method
        final List<ResourceId> files = new ArrayList<>();
        files.add(owner.file());
        files.addAll(ModuleDoors.siblings(this.at.load(), owner.file()));
        for (final ResourceId file : files) {
            final ScriptItems.Method method = this.at.of(XiniScriptQueries.SCRIPT_ITEMS, file)
                    .findMethod(ownerName, name);
            if (method != null) {
                return declared("", type.signature(), type.hasSelf(),
                        ItemTexts.documentation(this.at.load(), file, method.nameSpan()));
            }
        }
        return declared("", type.signature(), type.hasSelf(), null);
    }

    /**
     * Writes an enum variant whose fields have no names.
     *
     * @param owner the enum
     * @param name the name of the variant
     * @return the signature, or {@code null} when the enum has no such variant
     */
    @Nullable
    private Signature variant(@NotNull final XiniSymbol.Item owner, @NotNull final String name) {
        final TypeTable.EnumType type = this.types().enumType(owner);
        final String ownerName = ItemTexts.nameOf(this.at.load(), owner);
        if (type == null || ownerName == null) {
            return null;
        }
        for (final TypeTable.Variant variant : type.variants()) {
            if (variant.name().equals(name)) {
                return signature(ownerName + "::" + name + "(",
                        variant.fields().stream().map(field -> new Parameter(null, shown(field.type()))).toList(),
                        null, null);
            }
        }
        return null;
    }

    /**
     * Writes a constructor of an optional value or of a result.
     *
     * @param callee the constructor
     * @return the signature, in which a type that nothing settles is {@code T}, or {@code E} for an error
     */
    @NotNull
    private static Signature constructor(@NotNull final CaretTypes.Callee.Constructor callee) {
        final String open = callee.name().equals("Err") ? "E" : "T";
        final String type = callee.type().hasError() ? open : shown(callee.type());
        return signature(callee.name() + "(", List.of(new Parameter(null, type)), null, null);
    }

    /**
     * Writes a function in a section.
     *
     * @param callee the callee
     * @return the signature, without parameter names when the declaration is not found, or {@code null} when the
     *         callee is no function
     */
    @Nullable
    private Signature key(@NotNull final CaretTypes.Callee.Key callee) {
        final CheckType type = callee.type();
        if (type.form() != CheckType.Form.FUNCTION) {
            return null;
        }
        final CheckType result = type.arguments().getLast();
        final ResourceId file = ItemTexts.definingFile(this.at.load(), callee.key());
        final FunctionItemView item = ItemTexts.sectionFunction(this.at.load(), file, callee.key().path());
        final SyntaxToken name = item == null ? null : item.nameToken();
        if (name != null) {
            return signature((item.isWriting() ? "mut fn " : "fn ") + name.text() + "(", named(item, type), result,
                    ItemTexts.documentation(this.at.load(), file, name.span()));
        }
        return signature(callee.key().path().last() + ": fn(", unnamed(type), result, null);
    }

    /**
     * Returns the types that the scripts of the load declare.
     *
     * @return the type table
     */
    @NotNull
    private TypeTable types() {
        return this.at.load().evaluator().get(XiniScriptQueries.TYPE_TABLE, this.at.load().key());
    }

    /**
     * Writes the signature of a declared function.
     *
     * @param prefix words in front of the function
     * @param function the function
     * @param receiver whether the first parameter is the receiver
     * @param doc the documentation, or {@code null}
     * @return the signature
     */
    @NotNull
    private static Signature declared(@NotNull final String prefix, @NotNull final FunctionSignature function,
                                      final boolean receiver, @Nullable final LibraryDoc doc) {
        final List<Parameter> parameters = new ArrayList<>();
        for (final FunctionSignature.Parameter parameter : function.parameters()) {
            parameters.add(new Parameter(parameter.name(), shown(parameter.type())));
        }
        String head = (function.isSecret() ? "secret " : "") + prefix + (function.isMutating() ? "mut " : "") + "fn "
                + function.name() + "(";
        if (receiver && !parameters.isEmpty()) {
            head += parameters.removeFirst().name() + (parameters.isEmpty() ? "" : ", ");
        }
        return signature(head, parameters, function.result(), doc);
    }

    /**
     * Writes the signature of a built-in function or method for one call.
     *
     * @param function the function
     * @param types what its type parameters stand for, as far as that is known
     * @param doc the documentation, or {@code null}
     * @return the signature, in which a type parameter that is not known keeps its name
     */
    @NotNull
    private static Signature builtin(@NotNull final BuiltinSignature function,
                                     @NotNull final Map<String, CheckType> types,
                                     @Nullable final LibraryDoc doc) {
        final Map<String, CheckType> all = new HashMap<>(types);
        final List<Parameter> parameters = new ArrayList<>();
        for (final BuiltinSignature.Parameter parameter : function.parameters()) {
            parameters.add(new Parameter(parameter.name(), shown(instantiate(parameter.type(), all))));
        }
        final List<String> open = new ArrayList<>();
        for (final BuiltinSignature.TypeParameter parameter : function.typeParameters()) {
            if (!types.containsKey(parameter.name())) {
                open.add(parameter.bound() == BuiltinSignature.Bound.ANY ? parameter.name()
                        : parameter.name() + ": " + parameter.bound().key());
            }
        }
        String head = "fn " + function.name() + (open.isEmpty() ? "" : "<" + String.join(", ", open) + ">") + "(";
        if (function.form() == BuiltinSignature.Form.METHOD) {
            head += (function.isMutating() ? "mut self" : "self") + (parameters.isEmpty() ? "" : ", ");
        }
        return signature(head, parameters, instantiate(function.result(), all), doc);
    }

    /**
     * Fills in the type parameters of a type.
     *
     * @param type the type
     * @param types the known types, to which every other type parameter is added under its own name
     * @return the type
     */
    @NotNull
    private static CheckType instantiate(@NotNull final SignatureType type,
                                         @NotNull final Map<String, CheckType> types) {
        final List<SignatureType> pending = new ArrayList<>(List.of(type));
        while (!pending.isEmpty()) {
            switch (pending.removeLast()) {
                case final SignatureType.Variable variable -> types.computeIfAbsent(variable.name(),
                        name -> CheckType.of(XiniType.named(name)));
                case final SignatureType.Applied applied -> pending.addAll(applied.arguments());
                case final SignatureType.Fixed _ -> {
                    // has no type parameter
                }
            }
        }
        return type.instantiate(types);
    }

    /**
     * Writes the signature of a function of a capability.
     *
     * <p>The names of the parameters are those that its documentation explains.
     *
     * @param function the function
     * @return the signature
     */
    @NotNull
    private static Signature capability(@NotNull final CapabilityFunction function) {
        final LibraryDoc doc = documentation(function.declaration());
        final List<String> names = doc == null ? List.of() : List.copyOf(doc.parameters().keySet());
        final List<CheckType> types = function.parameterTypes();
        final List<Parameter> parameters = new ArrayList<>();
        for (int index = 0; index < types.size(); index++) {
            parameters.add(new Parameter(names.size() == types.size() ? names.get(index) : null,
                    shown(types.get(index))));
        }
        return signature("fn " + function.functionName() + "(", parameters, function.result(), doc);
    }

    /**
     * Reads the documentation of a declaration of the standard library.
     *
     * @param declaration the declaration
     * @return the documentation, or {@code null} when the library has no such part
     */
    @Nullable
    private static LibraryDoc documentation(@NotNull final BuiltinDeclaration declaration) {
        final LibraryPart part = LibraryTexts.find(declaration.source());
        return part == null ? null : LibraryDoc.of(part.text(), declaration.range());
    }

    /**
     * Joins the parameter names of a function in a section and the types that the checker read.
     *
     * @param item the function
     * @param type its type
     * @return the parameters, without names when the declaration has another number of them
     */
    @NotNull
    private static List<Parameter> named(@NotNull final FunctionItemView item, @NotNull final CheckType type) {
        final List<Parameter> types = unnamed(type);
        final List<ParamView> written = ItemTexts.parameters(item);
        if (written.size() != types.size()) {
            return types;
        }
        final List<Parameter> result = new ArrayList<>();
        for (int index = 0; index < types.size(); index++) {
            final SyntaxToken name = written.get(index).nameToken();
            result.add(new Parameter(name == null ? null : name.text(), types.get(index).type()));
        }
        return result;
    }

    /**
     * Returns the parameters of a function type.
     *
     * @param type the function type
     * @return the parameters without names
     */
    @NotNull
    private static List<Parameter> unnamed(@NotNull final CheckType type) {
        return type.arguments().subList(0, type.arguments().size() - 1).stream()
                .map(parameter -> new Parameter(null, shown(parameter))).toList();
    }

    /**
     * Writes a type.
     *
     * @param type the type
     * @return its name, with {@code _} for a part that has an error
     */
    @NotNull
    private static String shown(@NotNull final CheckType type) {
        return type.name().replace(CheckType.ERROR.name(), "_");
    }

    /**
     * Puts a signature together.
     *
     * @param head the text up to the first parameter
     * @param parameters the parameters
     * @param result the type of the result, or {@code null} to show none
     * @param doc the documentation, or {@code null}
     * @return the signature
     */
    @NotNull
    private static Signature signature(@NotNull final String head, @NotNull final List<Parameter> parameters,
                                       @Nullable final CheckType result, @Nullable final LibraryDoc doc) {
        final Signature.Builder signature = Signature.builder().text(head);
        String separator = "";
        for (final Parameter parameter : parameters) {
            signature.text(separator);
            separator = ", ";
            final String name = parameter.name();
            final String label = name == null ? parameter.type() : name + ": " + parameter.type();
            final String text = doc == null || name == null ? null : doc.parameters().get(name);
            if (text == null) {
                signature.parameter(label);
            } else {
                signature.parameter(label, Markup.markdown(StrangerMarkdown.line(text, DocLinks.NONE)));
            }
        }
        signature.text(result == null || result.form() == CheckType.Form.UNIT ? ")" : ") -> " + shown(result));
        final String documentation = doc == null ? "" : LibraryMarkdown.documentation(doc, DocLinks.NONE);
        return documentation.isEmpty() ? signature.build()
                : signature.documentation(Markup.markdown(documentation)).build();
    }

    /**
     * A parameter as it is shown.
     *
     * @param name its name, or {@code null} when the declaration has none
     * @param type its type
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Parameter(@Nullable String name, @NotNull String type) {
    }
}
