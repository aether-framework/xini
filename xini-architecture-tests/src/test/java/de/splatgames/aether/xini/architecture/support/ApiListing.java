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

package de.splatgames.aether.xini.architecture.support;

import org.jetbrains.annotations.NotNull;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.classfile.attribute.AnnotationDefaultAttribute;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.PermittedSubclassesAttribute;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.constantpool.DoubleEntry;
import java.lang.classfile.constantpool.FloatEntry;
import java.lang.classfile.constantpool.IntegerEntry;
import java.lang.classfile.constantpool.LongEntry;
import java.lang.classfile.constantpool.StringEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Renders a deterministic text listing of a compiled module's accessible API.
 *
 * <p>The listing includes stable and experimental declarations and omits internal declarations. Generic signatures,
 * implicit constructors, record-generated members, declaration-level nullability and compatibility marks come from
 * class files rather than source text. Type-use annotations are intentionally omitted. The stateless utility is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiSurface
 */
public final class ApiListing {

    /**
     * Descriptor of the declaration-level nullable marker.
     */
    private static final String NULLABLE = "Lorg/jetbrains/annotations/Nullable;";

    /**
     * Prefix of JetBrains compatibility-marker descriptors.
     */
    private static final String API_STATUS_PREFIX = "Lorg/jetbrains/annotations/ApiStatus$";

    /**
     * Descriptor of the standard deprecation marker.
     */
    private static final String DEPRECATED = "Ljava/lang/Deprecated;";

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private ApiListing() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders the accessible API of one module.
     *
     * <p>A type marked {@code ApiStatus.Internal} outside a package named {@code internal} is listed as
     * {@code internal}, and a package with that mark as one {@code internal package} line that stands for every type
     * in it, marked or not, so that such a mark is seen in review; a type in a package named {@code internal} is not
     * listed.
     *
     * @param surface scanned API surface
     * @param module module artifact id
     * @return listing with LF line endings and exactly one final line feed
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static String render(@NotNull final ApiSurface surface, @NotNull final String module) {
        Objects.requireNonNull(surface, "surface");
        Objects.requireNonNull(module, "module");
        final StringBuilder result = new StringBuilder();
        result.append("# Public and protected API of ").append(module)
                .append(" as compiled: one block per type, members indented. Generated, never edited.\n")
                .append("# A difference is an API change. Review it, then run: ")
                .append(regenerationCommand()).append('\n');
        final Set<String> internalPackages = new TreeSet<>();
        for (final ApiSurface.ApiClass apiClass : surface.classes()) {
            if (!module.equals(apiClass.module())) {
                continue;
            }
            if (apiClass.internalMark() == ApiSurface.InternalMark.PACKAGE) {
                internalPackages.add(packageName(apiClass.binaryName()));
                continue;
            }
            if (apiClass.stability() == ApiSurface.Stability.INTERNAL
                    && apiClass.internalMark() != ApiSurface.InternalMark.TYPE) {
                continue;
            }
            result.append('\n').append(renderType(apiClass)).append('\n');
            for (final String member : renderMembers(apiClass)) {
                result.append("    ").append(member).append('\n');
            }
        }
        for (final String packageName : internalPackages) {
            result.append("\ninternal package ").append(packageName).append('\n');
        }
        return result.toString();
    }

    /**
     * Returns the only command that rewrites generated API pins without updating unrelated expectations.
     *
     * @return shell command scoped to the two generated API-pin tests
     */
    @NotNull
    public static String regenerationCommand() {
        return "timeout 300 mvn -B -pl xini-architecture-tests -am clean verify -Daether.expect=update "
                + "-Dtest='ApiSurfaceGoldenTest,ExperimentalApiTest' -Dsurefire.failIfNoSpecifiedTests=false";
    }

    /**
     * Renders one type declaration from its class model.
     *
     * @param apiClass accessible class description
     * @return one complete type line
     */
    @NotNull
    private static String renderType(@NotNull final ApiSurface.ApiClass apiClass) {
        final ClassModel model = apiClass.model();
        final TypeKind kind = kind(model);
        final int flags = model.flags().flagsMask();
        final String packageName = packageName(apiClass.binaryName());
        final StringBuilder line = new StringBuilder();
        line.append(switch (apiClass.stability()) {
            case STABLE -> "stable";
            case EXPERIMENTAL -> "experimental";
            case INTERNAL -> "internal";
        })
                .append(' ').append(access(apiClass.accessFlags()));
        if (kind == TypeKind.CLASS && has(apiClass.accessFlags(), ClassFile.ACC_STATIC)) {
            line.append(" static");
        }
        if (kind == TypeKind.CLASS && has(flags, ClassFile.ACC_ABSTRACT)) {
            line.append(" abstract");
        }
        final PermittedSubclassesAttribute permitted = model.findAttribute(Attributes.permittedSubclasses())
                .orElse(null);
        if (kind != TypeKind.ENUM && permitted != null) {
            line.append(" sealed");
        }
        if (kind == TypeKind.CLASS && has(flags, ClassFile.ACC_FINAL)) {
            line.append(" final");
        }
        line.append(' ').append(kind.text()).append(' ').append(apiClass.binaryName());

        final java.lang.classfile.attribute.SignatureAttribute signatureAttribute =
                model.findAttribute(Attributes.signature()).orElse(null);
        final ClassSignature signature;
        if (signatureAttribute == null) {
            final Signature.ClassTypeSig superclass = model.superclass()
                    .map(entry -> (Signature.ClassTypeSig) Signature.of(entry.asSymbol()))
                    .orElseGet(() -> Signature.ClassTypeSig.of("java/lang/Object"));
            final Signature.ClassTypeSig[] interfaces = model.interfaces().stream()
                    .map(entry -> (Signature.ClassTypeSig) Signature.of(entry.asSymbol()))
                    .toArray(Signature.ClassTypeSig[]::new);
            signature = ClassSignature.of(superclass, interfaces);
        } else {
            signature = signatureAttribute.asClassSignature();
        }
        line.append(renderTypeParameters(signature.typeParameters(), packageName));
        final String superclass = renderSignature(signature.superclassSignature(), packageName);
        if (!"java.lang.Object".equals(superclass) && !"java.lang.Record".equals(superclass)
                && !superclass.startsWith("java.lang.Enum<")) {
            line.append(" extends ").append(superclass);
        }
        if (kind == TypeKind.INTERFACE && !signature.superinterfaceSignatures().isEmpty()) {
            line.append(" extends ").append(renderClassTypes(signature.superinterfaceSignatures(), packageName));
        } else if (kind != TypeKind.ANNOTATION && kind != TypeKind.INTERFACE
                && !signature.superinterfaceSignatures().isEmpty()) {
            line.append(" implements ").append(renderClassTypes(signature.superinterfaceSignatures(), packageName));
        }
        if (kind != TypeKind.ENUM && permitted != null) {
            line.append(" permits ").append(permitted.permittedSubclasses().stream()
                    .map(entry -> renderClassName(entry.asInternalName(), packageName))
                    .reduce((final String left, final String right) -> left + ", " + right)
                    .orElseThrow());
        }
        line.append(renderMarks(model));
        return line.toString();
    }

    /**
     * Renders public and protected members in contract order.
     *
     * @param apiClass declaring class
     * @return mutable member lines local to the rendering operation
     */
    @NotNull
    private static List<String> renderMembers(@NotNull final ApiSurface.ApiClass apiClass) {
        final ClassModel model = apiClass.model();
        final String packageName = packageName(apiClass.binaryName());
        final List<String> result = new ArrayList<>();
        for (final FieldModel field : model.fields()) {
            if (has(field.flags().flagsMask(), ClassFile.ACC_ENUM)) {
                result.add("constant " + field.fieldName().stringValue() + renderMarks(field));
            }
        }
        final RecordAttribute record = model.findAttribute(Attributes.record()).orElse(null);
        if (record != null) {
            for (final RecordComponentInfo component : record.components()) {
                result.add("component " + component.name().stringValue());
            }
        }
        model.fields().stream()
                .filter(field -> publicOrProtected(field.flags().flagsMask()))
                .filter(field -> !has(field.flags().flagsMask(), ClassFile.ACC_ENUM))
                .filter(field -> !has(field.flags().flagsMask(), ClassFile.ACC_SYNTHETIC))
                .sorted(Comparator.comparing(field -> field.fieldName().stringValue()))
                .map(field -> renderField(field, packageName))
                .forEach(result::add);
        model.methods().stream()
                .filter(method -> "<init>".equals(method.methodName().stringValue()))
                .filter(method -> publicOrProtected(method.flags().flagsMask()))
                .filter(method -> !has(method.flags().flagsMask(), ClassFile.ACC_SYNTHETIC))
                .sorted(Comparator.comparing(method -> method.methodType().stringValue()))
                .map(method -> renderConstructor(method, packageName))
                .forEach(result::add);
        model.methods().stream()
                .filter(method -> !"<init>".equals(method.methodName().stringValue()))
                .filter(method -> !"<clinit>".equals(method.methodName().stringValue()))
                .filter(method -> publicOrProtected(method.flags().flagsMask()))
                .filter(method -> !has(method.flags().flagsMask(), ClassFile.ACC_SYNTHETIC))
                .filter(method -> !has(method.flags().flagsMask(), ClassFile.ACC_BRIDGE))
                .sorted(Comparator.comparing((final MethodModel method) -> method.methodName().stringValue())
                        .thenComparing(method -> method.methodType().stringValue()))
                .map(method -> renderMethod(method, model, packageName))
                .forEach(result::add);
        return result;
    }

    /**
     * Renders one accessible field.
     *
     * @param field field model
     * @param packageName declaring package
     * @return complete field line without indentation
     */
    @NotNull
    private static String renderField(@NotNull final FieldModel field, @NotNull final String packageName) {
        final int flags = field.flags().flagsMask();
        final StringBuilder line = new StringBuilder(access(flags));
        if (has(flags, ClassFile.ACC_STATIC)) {
            line.append(" static");
        }
        if (has(flags, ClassFile.ACC_FINAL)) {
            line.append(" final");
        }
        line.append(" field ").append(field.fieldName().stringValue()).append(": ");
        if (hasAnnotation(field, NULLABLE)) {
            line.append("@Nullable ");
        }
        line.append(renderSignature(fieldSignature(field), packageName));
        final ConstantValueAttribute constant = field.findAttribute(Attributes.constantValue()).orElse(null);
        if (constant != null) {
            line.append(" = ").append(renderConstant(field.fieldType().stringValue(), constant));
        }
        return line.append(renderMarks(field)).toString();
    }

    /**
     * Renders one accessible constructor.
     *
     * @param method constructor model
     * @param packageName declaring package
     * @return complete constructor line without indentation
     */
    @NotNull
    private static String renderConstructor(@NotNull final MethodModel method, @NotNull final String packageName) {
        return access(method.flags().flagsMask()) + " constructor("
                + renderParameters(method, packageName) + ")" + renderThrows(method, packageName)
                + renderMarks(method);
    }

    /**
     * Renders one accessible ordinary method.
     *
     * @param method method model
     * @param owner declaring class model
     * @param packageName declaring package
     * @return complete method line without indentation
     */
    @NotNull
    private static String renderMethod(@NotNull final MethodModel method, @NotNull final ClassModel owner,
                                       @NotNull final String packageName) {
        final int flags = method.flags().flagsMask();
        final StringBuilder line = new StringBuilder(access(flags));
        if (has(flags, ClassFile.ACC_STATIC)) {
            line.append(" static");
        }
        if (!has(owner.flags().flagsMask(), ClassFile.ACC_INTERFACE) && has(flags, ClassFile.ACC_ABSTRACT)) {
            line.append(" abstract");
        }
        if (has(owner.flags().flagsMask(), ClassFile.ACC_INTERFACE)
                && !has(flags, ClassFile.ACC_ABSTRACT) && !has(flags, ClassFile.ACC_STATIC)) {
            line.append(" default");
        }
        if (has(flags, ClassFile.ACC_FINAL)) {
            line.append(" final");
        }
        final MethodSignature signature = methodSignature(method);
        line.append(" method ").append(method.methodName().stringValue())
                .append(renderTypeParameters(signature.typeParameters(), packageName))
                .append('(').append(renderParameters(method, packageName)).append("): ");
        if (hasAnnotation(method, NULLABLE)) {
            line.append("@Nullable ");
        }
        line.append(renderSignature(signature.result(), packageName))
                .append(renderDefault(method, packageName))
                .append(renderThrows(method, packageName))
                .append(renderMarks(method));
        return line.toString();
    }

    /**
     * Renders method parameters with right-aligned declaration annotations.
     *
     * @param method method or constructor
     * @param packageName declaring package
     * @return comma-separated parameter text
     */
    @NotNull
    private static String renderParameters(@NotNull final MethodModel method, @NotNull final String packageName) {
        final List<Signature> descriptorArguments = method.methodTypeSymbol().parameterList().stream()
                .map(Signature::of)
                .toList();
        final java.lang.classfile.attribute.SignatureAttribute signatureAttribute =
                method.findAttribute(Attributes.signature()).orElse(null);
        final List<Signature> signatureArguments = signatureAttribute == null
                ? descriptorArguments : signatureAttribute.asMethodSignature().arguments();
        final int leading = descriptorArguments.size() - signatureArguments.size();
        final List<Signature> arguments = new ArrayList<>(descriptorArguments.subList(0, leading));
        arguments.addAll(signatureArguments);
        final List<List<Annotation>> annotationTable = parameterAnnotations(method);
        final int annotationLeading = arguments.size() - annotationTable.size();
        final List<String> rendered = new ArrayList<>();
        for (int index = 0; index < arguments.size(); index++) {
            final StringBuilder parameter = new StringBuilder();
            final int annotationIndex = index - annotationLeading;
            if (annotationIndex >= 0 && containsAnnotation(annotationTable.get(annotationIndex), NULLABLE)) {
                parameter.append("@Nullable ");
            }
            final boolean varargs = index == arguments.size() - 1
                    && has(method.flags().flagsMask(), ClassFile.ACC_VARARGS)
                    && arguments.get(index) instanceof Signature.ArrayTypeSig;
            if (varargs) {
                final Signature.ArrayTypeSig array = (Signature.ArrayTypeSig) arguments.get(index);
                parameter.append(renderSignature(array.componentSignature(), packageName)).append("...");
            } else {
                parameter.append(renderSignature(arguments.get(index), packageName));
            }
            rendered.add(parameter.toString());
        }
        return String.join(", ", rendered);
    }

    /**
     * Returns class-retained declaration annotations for method parameters.
     *
     * @param method method model
     * @return annotation table, empty when the attribute is absent
     */
    @NotNull
    private static List<List<Annotation>> parameterAnnotations(@NotNull final MethodModel method) {
        final RuntimeInvisibleParameterAnnotationsAttribute attribute =
                method.findAttribute(Attributes.runtimeInvisibleParameterAnnotations()).orElse(null);
        return attribute == null ? List.of() : attribute.parameterAnnotations();
    }

    /**
     * Renders declared throwable types, preferring a non-empty generic signature list.
     *
     * @param method method or constructor
     * @param packageName declaring package
     * @return empty text or a leading-space throws clause
     */
    @NotNull
    private static String renderThrows(@NotNull final MethodModel method, @NotNull final String packageName) {
        final java.lang.classfile.attribute.SignatureAttribute signatureAttribute =
                method.findAttribute(Attributes.signature()).orElse(null);
        if (signatureAttribute != null && !signatureAttribute.asMethodSignature().throwableSignatures().isEmpty()) {
            final List<String> types = signatureAttribute.asMethodSignature().throwableSignatures().stream()
                    .map(type -> renderSignature(type, packageName))
                    .toList();
            return " throws " + String.join(", ", types);
        }
        final ExceptionsAttribute exceptions = method.findAttribute(Attributes.exceptions()).orElse(null);
        if (exceptions == null || exceptions.exceptions().isEmpty()) {
            return "";
        }
        final List<String> types = exceptions.exceptions().stream()
                .map(entry -> renderClassName(entry.asInternalName(), packageName))
                .toList();
        return " throws " + String.join(", ", types);
    }

    /**
     * Renders an annotation-member default when the method carries one.
     *
     * @param method annotation-member method
     * @param packageName declaring package
     * @return empty text or a leading-space default clause
     */
    @NotNull
    private static String renderDefault(@NotNull final MethodModel method, @NotNull final String packageName) {
        final AnnotationDefaultAttribute attribute = method.findAttribute(Attributes.annotationDefault()).orElse(null);
        return attribute == null ? "" : " default " + renderAnnotationValue(attribute.defaultValue(), packageName);
    }

    /**
     * Renders an annotation element value without depending on implementation-specific {@code toString()} output.
     *
     * @param value annotation value
     * @param packageName declaring package
     * @return deterministic Java-like annotation value
     */
    @NotNull
    private static String renderAnnotationValue(@NotNull final AnnotationValue value,
                                                @NotNull final String packageName) {
        if (value instanceof final AnnotationValue.OfBoolean booleanValue) {
            return Boolean.toString(booleanValue.booleanValue());
        }
        if (value instanceof final AnnotationValue.OfByte byteValue) {
            return Byte.toString(byteValue.byteValue());
        }
        if (value instanceof final AnnotationValue.OfChar charValue) {
            return Integer.toString(charValue.charValue());
        }
        if (value instanceof final AnnotationValue.OfShort shortValue) {
            return Short.toString(shortValue.shortValue());
        }
        if (value instanceof final AnnotationValue.OfInt intValue) {
            return Integer.toString(intValue.intValue());
        }
        if (value instanceof final AnnotationValue.OfLong longValue) {
            return Long.toString(longValue.longValue());
        }
        if (value instanceof final AnnotationValue.OfFloat floatValue) {
            return Float.toString(floatValue.floatValue());
        }
        if (value instanceof final AnnotationValue.OfDouble doubleValue) {
            return Double.toString(doubleValue.doubleValue());
        }
        if (value instanceof final AnnotationValue.OfString stringValue) {
            return quote(stringValue.stringValue());
        }
        if (value instanceof final AnnotationValue.OfClass classValue) {
            return renderDescriptorClassName(classValue.className().stringValue(), packageName) + ".class";
        }
        if (value instanceof final AnnotationValue.OfEnum enumValue) {
            return renderDescriptorClassName(enumValue.className().stringValue(), packageName) + "."
                    + enumValue.constantName().stringValue();
        }
        if (value instanceof final AnnotationValue.OfArray arrayValue) {
            return "{" + String.join(", ", arrayValue.values().stream()
                    .map(entry -> renderAnnotationValue(entry, packageName)).toList()) + "}";
        }
        if (value instanceof final AnnotationValue.OfAnnotation annotationValue) {
            return renderAnnotation(annotationValue.annotation(), packageName);
        }
        throw new IllegalArgumentException("unknown annotation value " + value);
    }

    /**
     * Renders one nested annotation value.
     *
     * @param annotation nested annotation
     * @param packageName declaring package
     * @return deterministic annotation syntax
     */
    @NotNull
    private static String renderAnnotation(@NotNull final Annotation annotation, @NotNull final String packageName) {
        final List<String> elements = annotation.elements().stream()
                .map(element -> renderAnnotationElement(element, packageName))
                .toList();
        return "@" + renderDescriptorClassName(annotation.className().stringValue(), packageName)
                + (elements.isEmpty() ? "" : "(" + String.join(", ", elements) + ")");
    }

    /**
     * Renders one named nested-annotation element.
     *
     * @param element annotation element
     * @param packageName declaring package
     * @return element name and value
     */
    @NotNull
    private static String renderAnnotationElement(@NotNull final AnnotationElement element,
                                                  @NotNull final String packageName) {
        return element.name().stringValue() + " = " + renderAnnotationValue(element.value(), packageName);
    }

    /**
     * Returns a field's generic signature or descriptor signature.
     *
     * @param field field model
     * @return parsed field type
     */
    @NotNull
    private static Signature fieldSignature(@NotNull final FieldModel field) {
        final java.lang.classfile.attribute.SignatureAttribute signature =
                field.findAttribute(Attributes.signature()).orElse(null);
        return signature == null ? Signature.of(field.fieldTypeSymbol()) : signature.asTypeSignature();
    }

    /**
     * Returns a method's generic signature or descriptor signature.
     *
     * @param method method model
     * @return parsed method signature
     */
    @NotNull
    private static MethodSignature methodSignature(@NotNull final MethodModel method) {
        final java.lang.classfile.attribute.SignatureAttribute signature =
                method.findAttribute(Attributes.signature()).orElse(null);
        return signature == null ? MethodSignature.of(method.methodTypeSymbol()) : signature.asMethodSignature();
    }

    /**
     * Renders generic type parameters with bounds.
     *
     * @param parameters type parameters
     * @param packageName declaring package
     * @return empty text or an angle-bracketed parameter list
     */
    @NotNull
    private static String renderTypeParameters(@NotNull final List<Signature.TypeParam> parameters,
                                               @NotNull final String packageName) {
        if (parameters.isEmpty()) {
            return "";
        }
        final List<String> rendered = new ArrayList<>();
        for (final Signature.TypeParam parameter : parameters) {
            final List<String> bounds = new ArrayList<>();
            final String classBound = parameter.classBound()
                    .map(bound -> renderSignature(bound, packageName))
                    .orElse(null);
            if (classBound != null && (!"java.lang.Object".equals(classBound)
                    || !parameter.interfaceBounds().isEmpty())) {
                bounds.add(classBound);
            }
            parameter.interfaceBounds().stream()
                    .map(bound -> renderSignature(bound, packageName))
                    .forEach(bounds::add);
            rendered.add(parameter.identifier() + (bounds.isEmpty() ? "" : " extends " + String.join(" & ", bounds)));
        }
        return "<" + String.join(", ", rendered) + ">";
    }

    /**
     * Renders a list of class signatures.
     *
     * @param types class signatures
     * @param packageName declaring package
     * @return comma-separated class types
     */
    @NotNull
    private static String renderClassTypes(@NotNull final List<Signature.ClassTypeSig> types,
                                           @NotNull final String packageName) {
        return String.join(", ", types.stream().map(type -> renderSignature(type, packageName)).toList());
    }

    /**
     * Renders one parsed JVM type signature in Java-like form.
     *
     * @param signature parsed signature
     * @param packageName declaring package
     * @return rendered type
     */
    @NotNull
    private static String renderSignature(@NotNull final Signature signature, @NotNull final String packageName) {
        if (signature instanceof final Signature.BaseTypeSig base) {
            return switch (base.baseType()) {
                case 'B' -> "byte";
                case 'C' -> "char";
                case 'D' -> "double";
                case 'F' -> "float";
                case 'I' -> "int";
                case 'J' -> "long";
                case 'S' -> "short";
                case 'V' -> "void";
                case 'Z' -> "boolean";
                default -> throw new IllegalArgumentException("unknown base type " + base.baseType());
            };
        }
        if (signature instanceof final Signature.TypeVarSig variable) {
            return variable.identifier();
        }
        if (signature instanceof final Signature.ArrayTypeSig array) {
            return renderSignature(array.componentSignature(), packageName) + "[]";
        }
        if (signature instanceof final Signature.ClassTypeSig type) {
            final StringBuilder rendered = new StringBuilder();
            if (type.outerType().isPresent()) {
                rendered.append(renderSignature(type.outerType().orElseThrow(), packageName))
                        .append('$').append(type.className());
            } else {
                rendered.append(renderClassName(type.className(), packageName));
            }
            if (!type.typeArgs().isEmpty()) {
                rendered.append('<');
                final List<String> arguments = type.typeArgs().stream()
                        .map(argument -> renderTypeArgument(argument, packageName))
                        .toList();
                rendered.append(String.join(", ", arguments)).append('>');
            }
            return rendered.toString();
        }
        throw new IllegalArgumentException("unknown signature " + signature.signatureString());
    }

    /**
     * Renders one generic type argument.
     *
     * @param argument parsed type argument
     * @param packageName declaring package
     * @return rendered wildcard or bound
     */
    @NotNull
    private static String renderTypeArgument(@NotNull final Signature.TypeArg argument,
                                             @NotNull final String packageName) {
        if (argument instanceof Signature.TypeArg.Unbounded) {
            return "?";
        }
        final Signature.TypeArg.Bounded bounded = (Signature.TypeArg.Bounded) argument;
        final String type = renderSignature(bounded.boundType(), packageName);
        return switch (bounded.wildcardIndicator()) {
            case NONE -> type;
            case EXTENDS -> "? extends " + type;
            case SUPER -> "? super " + type;
        };
    }

    /**
     * Renders a class descriptor used by an annotation value.
     *
     * @param descriptor JVM class descriptor
     * @param packageName declaring package
     * @return dotted class name relative to the declaring package when exact
     */
    @NotNull
    private static String renderDescriptorClassName(@NotNull final String descriptor,
                                                    @NotNull final String packageName) {
        if (descriptor.length() < 3 || descriptor.charAt(0) != 'L'
                || descriptor.charAt(descriptor.length() - 1) != ';') {
            throw new IllegalArgumentException("invalid annotation class descriptor " + descriptor);
        }
        return renderClassName(descriptor.substring(1, descriptor.length() - 1), packageName);
    }

    /**
     * Renders one JVM internal class name relative to the declaring package when exact.
     *
     * @param internalName JVM internal class name
     * @param packageName declaring package
     * @return dotted package name with nested-class dollar signs retained
     */
    @NotNull
    private static String renderClassName(@NotNull final String internalName, @NotNull final String packageName) {
        final String binaryName = internalName.replace('/', '.');
        final String prefix = packageName.isEmpty() ? "" : packageName + ".";
        return binaryName.startsWith(prefix) && binaryName.indexOf('.', prefix.length()) < 0
                ? binaryName.substring(prefix.length()) : binaryName;
    }

    /**
     * Renders a constant according to its declared field descriptor.
     *
     * @param descriptor field descriptor
     * @param attribute constant-value attribute
     * @return Java-like deterministic constant text
     */
    @NotNull
    private static String renderConstant(@NotNull final String descriptor,
                                         @NotNull final ConstantValueAttribute attribute) {
        return switch (descriptor.charAt(0)) {
            case 'Z' -> ((IntegerEntry) attribute.constant()).intValue() == 0 ? "false" : "true";
            case 'C' -> Integer.toString(((IntegerEntry) attribute.constant()).intValue());
            case 'B', 'S', 'I' -> Integer.toString(((IntegerEntry) attribute.constant()).intValue());
            case 'J' -> Long.toString(((LongEntry) attribute.constant()).longValue());
            case 'F' -> Float.toString(((FloatEntry) attribute.constant()).floatValue());
            case 'D' -> Double.toString(((DoubleEntry) attribute.constant()).doubleValue());
            case 'L' -> quote(((StringEntry) attribute.constant()).stringValue());
            default -> throw new IllegalArgumentException("unsupported constant descriptor " + descriptor);
        };
    }

    /**
     * Quotes a string as printable ASCII without introducing extra listing lines.
     *
     * @param text raw constant text
     * @return double-quoted escaped text
     */
    @NotNull
    private static String quote(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length() + 2).append('"');
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit == '\\' || unit == '"') {
                result.append('\\').append(unit);
            } else if (unit < 0x20 || unit == 0x7F || unit > 0x7E) {
                result.append("\\u").append(String.format(java.util.Locale.ROOT, "%04X", (int) unit));
            } else {
                result.append(unit);
            }
        }
        return result.append('"').toString();
    }

    /**
     * Renders direct compatibility annotations in lexical order.
     *
     * @param element class, field or method
     * @return zero or more leading-space marks
     */
    @NotNull
    private static String renderMarks(@NotNull final AttributedElement element) {
        final List<String> marks = new ArrayList<>();
        final RuntimeInvisibleAnnotationsAttribute invisible =
                element.findAttribute(Attributes.runtimeInvisibleAnnotations()).orElse(null);
        if (invisible != null) {
            addMarks(invisible.annotations(), marks);
        }
        final RuntimeVisibleAnnotationsAttribute visible =
                element.findAttribute(Attributes.runtimeVisibleAnnotations()).orElse(null);
        if (visible != null) {
            addMarks(visible.annotations(), marks);
        }
        return marks.stream().distinct().sorted().reduce("", (left, right) -> left + " " + right);
    }

    /**
     * Adds recognized compatibility marks from one annotation table.
     *
     * @param annotations annotation table
     * @param marks destination list
     */
    private static void addMarks(@NotNull final List<Annotation> annotations, @NotNull final List<String> marks) {
        for (final Annotation annotation : annotations) {
            final String descriptor = annotation.className().stringValue();
            if (descriptor.startsWith(API_STATUS_PREFIX) && descriptor.endsWith(";")) {
                marks.add("@ApiStatus."
                        + descriptor.substring(API_STATUS_PREFIX.length(), descriptor.length() - 1));
            } else if (DEPRECATED.equals(descriptor)) {
                marks.add("@Deprecated");
            }
        }
    }

    /**
     * Tests declaration annotations retained in either standard class-file attribute.
     *
     * @param element attributed declaration
     * @param descriptor annotation descriptor
     * @return whether the declaration directly carries the annotation
     */
    private static boolean hasAnnotation(@NotNull final AttributedElement element,
                                         @NotNull final String descriptor) {
        final RuntimeInvisibleAnnotationsAttribute invisible =
                element.findAttribute(Attributes.runtimeInvisibleAnnotations()).orElse(null);
        if (invisible != null && containsAnnotation(invisible.annotations(), descriptor)) {
            return true;
        }
        final RuntimeVisibleAnnotationsAttribute visible =
                element.findAttribute(Attributes.runtimeVisibleAnnotations()).orElse(null);
        return visible != null && containsAnnotation(visible.annotations(), descriptor);
    }

    /**
     * Searches an annotation table by descriptor.
     *
     * @param annotations annotation table
     * @param descriptor descriptor to find
     * @return whether the descriptor occurs
     */
    private static boolean containsAnnotation(@NotNull final List<Annotation> annotations,
                                              @NotNull final String descriptor) {
        return annotations.stream().anyMatch(annotation -> descriptor.equals(annotation.className().stringValue()));
    }

    /**
     * Selects the listing kind of a class model.
     *
     * @param model class model
     * @return declaration kind
     */
    @NotNull
    private static TypeKind kind(@NotNull final ClassModel model) {
        final int flags = model.flags().flagsMask();
        if (has(flags, ClassFile.ACC_ANNOTATION)) {
            return TypeKind.ANNOTATION;
        }
        if (has(flags, ClassFile.ACC_INTERFACE)) {
            return TypeKind.INTERFACE;
        }
        if (has(flags, ClassFile.ACC_ENUM)) {
            return TypeKind.ENUM;
        }
        if (model.findAttribute(Attributes.record()).isPresent()) {
            return TypeKind.RECORD;
        }
        return TypeKind.CLASS;
    }

    /**
     * Renders public before protected when both flags are present.
     *
     * @param flags class-file access mask
     * @return access token
     */
    @NotNull
    private static String access(final int flags) {
        return has(flags, ClassFile.ACC_PUBLIC) ? "public" : "protected";
    }

    /**
     * Tests public or protected accessibility.
     *
     * @param flags class-file access mask
     * @return whether either API access bit is set
     */
    private static boolean publicOrProtected(final int flags) {
        return has(flags, ClassFile.ACC_PUBLIC) || has(flags, ClassFile.ACC_PROTECTED);
    }

    /**
     * Tests one class-file flag.
     *
     * @param flags class-file access mask
     * @param flag flag bit
     * @return whether the bit is set
     */
    private static boolean has(final int flags, final int flag) {
        return (flags & flag) != 0;
    }

    /**
     * Returns a class's binary package name.
     *
     * @param binaryName binary class name
     * @return package name, or the empty string for the unnamed package
     */
    @NotNull
    private static String packageName(@NotNull final String binaryName) {
        final int separator = binaryName.lastIndexOf('.');
        return separator < 0 ? "" : binaryName.substring(0, separator);
    }

    /**
     * Identifies the declaration keyword used in a type line.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TypeKind {

        /**
         * Annotation interface.
         */
        ANNOTATION("annotation"),

        /**
         * Ordinary interface.
         */
        INTERFACE("interface"),

        /**
         * Enum declaration.
         */
        ENUM("enum"),

        /**
         * Record declaration.
         */
        RECORD("record"),

        /**
         * Ordinary class.
         */
        CLASS("class");

        /**
         * Listing keyword.
         */
        @NotNull
        private final String text;

        /**
         * Stores the listing keyword.
         *
         * @param text listing keyword
         */
        TypeKind(@NotNull final String text) {
            this.text = text;
        }

        /**
         * Returns the listing keyword.
         *
         * @return declaration keyword
         */
        @NotNull
        private String text() {
            return this.text;
        }
    }
}
