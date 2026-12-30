final XiniConfig config = Xini.parse("#xini 1\n[s]\nmatrix: List<List<int>> = [[1], [2, 3]]\n");
final List<List<Integer>> matrix = config.get("s.matrix",
        new XiniTypeToken<List<List<Integer>>>() { });
return matrix;
