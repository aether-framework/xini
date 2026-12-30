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

package de.splatgames.aether.xini.syntax.view.script;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.body.CheckBodyView;
import de.splatgames.aether.xini.syntax.view.script.body.FunctionBodyView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import de.splatgames.aether.xini.syntax.view.script.body.StructuredBodyView;
import de.splatgames.aether.xini.syntax.parse.ScriptParseSupport;
import de.splatgames.aether.xini.syntax.view.script.declaration.AttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternCapabilityDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FieldDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.LibraryAttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.VariantView;
import de.splatgames.aether.xini.syntax.view.script.declaration.WhereClauseView;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BreakExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.ContinueExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldInitView;
import de.splatgames.aether.xini.syntax.view.script.expression.ForExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.InterpolationView;
import de.splatgames.aether.xini.syntax.view.script.expression.LetConditionView;
import de.splatgames.aether.xini.syntax.view.script.expression.ListExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LoopExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapEntryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.PrefixExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.RangeExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ReturnExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.StructExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TemplateExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TupleExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.WhileExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.FieldPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.LiteralPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.OrPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.RangePatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.StructPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.TuplePatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.TupleStructPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.WildcardPatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.EmptyStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.ExprStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import de.splatgames.aether.xini.syntax.view.script.type.FunctionTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.ParenTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the common validation and description contract of every script view record.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptViewConstructionTest {

    /**
     * Applies the common constructor and description assertions to one view record.
     *
     * @param name simple view class name
     * @param body body containing a node accepted by the view
     * @param kind accepted node kind
     * @param constructor direct record constructor
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("views")
    @DisplayName("script views reject invalid nodes and describe no source text")
    void enforcesCommonContract(@NotNull final String name,
                                @NotNull final String body,
                                @NotNull final XiniKind kind,
                                @NotNull final Function<SyntaxNode, AstView> constructor) {
        assertCommon(name, kind, constructor, ScriptViewTest.node(body, kind));
    }

    /**
     * Applies the common constructor and description assertions to one statement, item, type or body record.
     *
     * @param name simple view class name
     * @param source complete source containing a node accepted by the view
     * @param kind accepted node kind
     * @param constructor direct record constructor
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("stageViews")
    @DisplayName("statement, item and type views reject invalid nodes and describe no source text")
    void enforcesStageViewContract(@NotNull final String name,
                                   @NotNull final String source,
                                   @NotNull final XiniKind kind,
                                   @NotNull final Function<SyntaxNode, AstView> constructor) {
        assertCommon(name, kind, constructor, ScriptViewTest.documentNode(source, kind));
    }

    /**
     * Applies the common constructor and description assertions to one record over a library form.
     *
     * @param name simple view class name
     * @param source complete library source containing a node accepted by the view
     * @param kind accepted node kind
     * @param constructor direct record constructor
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("libraryViews")
    @DisplayName("library views reject invalid nodes and describe no source text")
    void enforcesLibraryViewContract(@NotNull final String name,
                                     @NotNull final String source,
                                     @NotNull final XiniKind kind,
                                     @NotNull final Function<SyntaxNode, AstView> constructor) {
        final SyntaxNode node = StreamSupport.stream(
                        ScriptParseSupport.library(source).tree().root().descendants().spliterator(), false)
                .filter(candidate -> candidate.kind().equals(kind.kind())).findFirst().orElseThrow();
        assertCommon(name, kind, constructor, node);
    }

    /**
     * Supplies one accepted node and direct constructor for every record over a library form.
     *
     * @return common-contract cases
     */
    @NotNull
    private static Stream<Arguments> libraryViews() {
        return Stream.of(
                Arguments.of("LibraryAttributeView", "script { #[intrinsic] pub type T; }\n",
                        XiniKind.LIBRARY_ATTRIBUTE, constructor(LibraryAttributeView::new)),
                Arguments.of("TypeParamListView", "script { pub type T<U>; }\n",
                        XiniKind.TYPE_PARAM_LIST, constructor(TypeParamListView::new)),
                Arguments.of("WhereClauseView", "script { fn f() where T: data; }\n",
                        XiniKind.WHERE_CLAUSE, constructor(WhereClauseView::new)));
    }

    /**
     * Supplies one accepted node and direct constructor for every script view record.
     *
     * @return common-contract cases
     */
    @NotNull
    private static Stream<Arguments> views() {
        return Stream.of(
                Arguments.of("LiteralExprView", "1", XiniKind.LITERAL_EXPR, constructor(LiteralExprView::new)),
                Arguments.of("TemplateExprView", "\"a\\{name}\"", XiniKind.TEMPLATE_EXPR,
                        constructor(TemplateExprView::new)),
                Arguments.of("NameExprView", "name", XiniKind.NAME_EXPR, constructor(NameExprView::new)),
                Arguments.of("AnchorExprView", "self", XiniKind.ANCHOR_EXPR, constructor(AnchorExprView::new)),
                Arguments.of("ParenExprView", "(name)", XiniKind.PAREN_EXPR, constructor(ParenExprView::new)),
                Arguments.of("TupleExprView", "(a, b)", XiniKind.TUPLE_EXPR, constructor(TupleExprView::new)),
                Arguments.of("ListExprView", "[a]", XiniKind.LIST_EXPR, constructor(ListExprView::new)),
                Arguments.of("MapExprView", "[a: b]", XiniKind.MAP_EXPR, constructor(MapExprView::new)),
                Arguments.of("StructExprView", "Point { x: a, ..base }", XiniKind.STRUCT_EXPR,
                        constructor(StructExprView::new)),
                Arguments.of("BlockExprView", "{ a }", XiniKind.BLOCK_EXPR, constructor(BlockExprView::new)),
                Arguments.of("IfExprView", "if a { b } else { c }", XiniKind.IF_EXPR,
                        constructor(IfExprView::new)),
                Arguments.of("MatchExprView", "match a { _ => b }", XiniKind.MATCH_EXPR,
                        constructor(MatchExprView::new)),
                Arguments.of("LoopExprView", "loop { break }", XiniKind.LOOP_EXPR, constructor(LoopExprView::new)),
                Arguments.of("WhileExprView", "while a { break }", XiniKind.WHILE_EXPR,
                        constructor(WhileExprView::new)),
                Arguments.of("ForExprView", "for x in xs { x }", XiniKind.FOR_EXPR,
                        constructor(ForExprView::new)),
                Arguments.of("ClosureExprView", "|x| x", XiniKind.CLOSURE_EXPR,
                        constructor(ClosureExprView::new)),
                Arguments.of("ReturnExprView", "|x| return x", XiniKind.RETURN_EXPR,
                        constructor(ReturnExprView::new)),
                Arguments.of("BreakExprView", "loop { break x }", XiniKind.BREAK_EXPR,
                        constructor(BreakExprView::new)),
                Arguments.of("ContinueExprView", "loop { continue }", XiniKind.CONTINUE_EXPR,
                        constructor(ContinueExprView::new)),
                Arguments.of("PrefixExprView", "-1", XiniKind.PREFIX_EXPR, constructor(PrefixExprView::new)),
                Arguments.of("BinaryExprView", "a + b", XiniKind.BINARY_EXPR, constructor(BinaryExprView::new)),
                Arguments.of("FieldExprView", "a.b", XiniKind.FIELD_EXPR, constructor(FieldExprView::new)),
                Arguments.of("MethodCallExprView", "a.b()", XiniKind.METHOD_CALL_EXPR,
                        constructor(MethodCallExprView::new)),
                Arguments.of("CallExprView", "a()", XiniKind.CALL_EXPR, constructor(CallExprView::new)),
                Arguments.of("IndexExprView", "a[0]", XiniKind.INDEX_EXPR, constructor(IndexExprView::new)),
                Arguments.of("TryExprView", "a?", XiniKind.TRY_EXPR, constructor(TryExprView::new)),
                Arguments.of("StructuredBodyView", "a", XiniKind.SCRIPT_BODY,
                        constructor(StructuredBodyView::new)),
                Arguments.of("InterpolationView", "\"a\\{name}\"", XiniKind.INTERPOLATION,
                        constructor(InterpolationView::new)),
                Arguments.of("MapEntryExprView", "[a: b]", XiniKind.MAP_ENTRY_EXPR,
                        constructor(MapEntryExprView::new)),
                Arguments.of("FieldInitView", "Point { x: a }", XiniKind.FIELD_INIT,
                        constructor(FieldInitView::new)),
                Arguments.of("IfArmView", "if a { b }", XiniKind.IF_ARM, constructor(IfArmView::new)),
                Arguments.of("LetConditionView", "if let x = a { b }", XiniKind.LET_CONDITION,
                        constructor(LetConditionView::new)),
                Arguments.of("MatchArmView", "match a { _ => b }", XiniKind.MATCH_ARM,
                        constructor(MatchArmView::new)),
                Arguments.of("RangeExprView", "for x in 1 ..= 9 { x }", XiniKind.RANGE_EXPR,
                        constructor(RangeExprView::new)),
                Arguments.of("ClosureParamView", "|x: T| x", XiniKind.CLOSURE_PARAM,
                        constructor(ClosureParamView::new)),
                Arguments.of("FieldPatternView", "match a { Point { x: y } => b }", XiniKind.FIELD_PATTERN,
                        constructor(FieldPatternView::new)),
                Arguments.of("WildcardPatternView", "match a { _ => b }", XiniKind.WILDCARD_PATTERN,
                        constructor(WildcardPatternView::new)),
                Arguments.of("LiteralPatternView", "match a { 1 => b }", XiniKind.LITERAL_PATTERN,
                        constructor(LiteralPatternView::new)),
                Arguments.of("RangePatternView", "match a { 1 ..= 9 => b }", XiniKind.RANGE_PATTERN,
                        constructor(RangePatternView::new)),
                Arguments.of("BindingPatternView", "match a { x => b }", XiniKind.BINDING_PATTERN,
                        constructor(BindingPatternView::new)),
                Arguments.of("NamePatternView", "match a { Mod::VALUE => b }", XiniKind.NAME_PATTERN,
                        constructor(NamePatternView::new)),
                Arguments.of("TupleStructPatternView", "match a { Some(x) => b }",
                        XiniKind.TUPLE_STRUCT_PATTERN, constructor(TupleStructPatternView::new)),
                Arguments.of("StructPatternView", "match a { Point { x } => b }", XiniKind.STRUCT_PATTERN,
                        constructor(StructPatternView::new)),
                Arguments.of("TuplePatternView", "match a { (x, _) => b }", XiniKind.TUPLE_PATTERN,
                        constructor(TuplePatternView::new)),
                Arguments.of("OrPatternView", "match a { 1 | 2 => b }", XiniKind.OR_PATTERN,
                        constructor(OrPatternView::new)));
    }

    /**
     * Supplies one accepted node and direct constructor for every statement, item, type and body view record.
     *
     * @return common-contract cases
     */
    @NotNull
    private static Stream<Arguments> stageViews() {
        return Stream.of(
                Arguments.of("LetStmtView", "x = ${ let x = 1; x }\n", XiniKind.LET_STMT,
                        constructor(LetStmtView::new)),
                Arguments.of("AssignStmtView", "x = ${ x += 1; x }\n", XiniKind.ASSIGN_STMT,
                        constructor(AssignStmtView::new)),
                Arguments.of("ExprStmtView", "x = ${ f(); x }\n", XiniKind.EXPR_STMT,
                        constructor(ExprStmtView::new)),
                Arguments.of("EmptyStmtView", "x = ${ ; x }\n", XiniKind.EMPTY_STMT,
                        constructor(EmptyStmtView::new)),
                Arguments.of("FnDeclView", "script { fn f() = 1; }\n", XiniKind.FN_DECL,
                        constructor(FnDeclView::new)),
                Arguments.of("StructDeclView", "script { struct S { x: int } }\n", XiniKind.STRUCT_DECL,
                        constructor(StructDeclView::new)),
                Arguments.of("EnumDeclView", "script { enum E { A } }\n", XiniKind.ENUM_DECL,
                        constructor(EnumDeclView::new)),
                Arguments.of("ConstDeclView", "script { const C: int = 1; }\n", XiniKind.CONST_DECL,
                        constructor(ConstDeclView::new)),
                Arguments.of("TypeAliasDeclView", "script { type T = int; }\n", XiniKind.TYPE_ALIAS_DECL,
                        constructor(TypeAliasDeclView::new)),
                Arguments.of("ImplDeclView", "script { impl S { } }\n", XiniKind.IMPL_DECL,
                        constructor(ImplDeclView::new)),
                Arguments.of("UseDeclView", "script { use app::T; }\n", XiniKind.USE_DECL,
                        constructor(UseDeclView::new)),
                Arguments.of("ExternFnDeclView", "script { extern fn f(); }\n", XiniKind.EXTERN_FN_DECL,
                        constructor(ExternFnDeclView::new)),
                Arguments.of("ExternCapabilityDeclView", "script { extern clock; }\n",
                        XiniKind.EXTERN_CAPABILITY_DECL, constructor(ExternCapabilityDeclView::new)),
                Arguments.of("AttributeView", "script { @allow fn f() = 1; }\n", XiniKind.ATTRIBUTE,
                        constructor(AttributeView::new)),
                Arguments.of("ParamListView", "fn f(x: int) = x\n", XiniKind.PARAM_LIST,
                        constructor(ParamListView::new)),
                Arguments.of("ParamView", "fn f(x: int) = x\n", XiniKind.PARAM,
                        constructor(ParamView::new)),
                Arguments.of("FieldDeclView", "script { struct S { x: int } }\n", XiniKind.FIELD_DECL,
                        constructor(FieldDeclView::new)),
                Arguments.of("VariantView", "script { enum E { A } }\n", XiniKind.VARIANT,
                        constructor(VariantView::new)),
                Arguments.of("NamedTypeView", "fn f(x: int) = x\n", XiniKind.TYPE_REFERENCE,
                        constructor(NamedTypeView::new)),
                Arguments.of("TupleTypeView", "fn f(x: (int, string)) = x\n", XiniKind.TUPLE_TYPE,
                        constructor(TupleTypeView::new)),
                Arguments.of("ParenTypeView", "fn f(x: (int)) = x\n", XiniKind.PAREN_TYPE,
                        constructor(ParenTypeView::new)),
                Arguments.of("FunctionTypeView", "fn f(x: fn(int)) = x\n", XiniKind.FUNCTION_TYPE,
                        constructor(FunctionTypeView::new)),
                Arguments.of("FunctionBodyView", "fn f() = 1\n", XiniKind.SCRIPT_BODY,
                        constructor(FunctionBodyView::new)),
                Arguments.of("CheckBodyView", "check c = true\n", XiniKind.SCRIPT_BODY,
                        constructor(CheckBodyView::new)),
                Arguments.of("ItemBlockBodyView", "script { fn f() = 1; }\n", XiniKind.SCRIPT_BODY,
                        constructor(ItemBlockBodyView::new)));
    }

    /**
     * Verifies common construction and source-text-free description behavior.
     *
     * @param name simple view class name
     * @param kind accepted node kind
     * @param constructor direct record constructor
     * @param valid accepted syntax node
     */
    private static void assertCommon(@NotNull final String name,
                                     @NotNull final XiniKind kind,
                                     @NotNull final Function<SyntaxNode, AstView> constructor,
                                     @NotNull final SyntaxNode valid) {
        final AstView view = constructor.apply(valid);
        final SyntaxNode foreign = kind == XiniKind.LITERAL_EXPR
                ? ScriptViewTest.node("private_marker", XiniKind.NAME_EXPR)
                : ScriptViewTest.node("\"private_marker\"", XiniKind.LITERAL_EXPR);

        assertThat(view.toString()).isEqualTo(name + '[' + kind.name() + '@'
                + valid.range().start() + ".." + valid.range().end() + ']');
        assertThatNullPointerException().isThrownBy(() -> constructor.apply(null));
        assertThatIllegalArgumentException().isThrownBy(() -> constructor.apply(foreign))
                .withMessageNotContaining("private_marker");
    }

    /**
     * Widens one record constructor to the shared view function type.
     *
     * @param constructor typed record constructor
     * @return widened constructor
     */
    @NotNull
    private static Function<SyntaxNode, AstView> constructor(
            @NotNull final Function<SyntaxNode, ? extends AstView> constructor) {
        return constructor::apply;
    }
}
