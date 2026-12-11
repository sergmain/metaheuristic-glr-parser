/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrToken;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;

/**
 * @author Sergio Lissner
 * Date: 9/12/2022
 * Time: 5:58 PM
 */
public class GlrStack {

    public record SyntaxTree(String symbol, @Nullable GlrToken token, @Nullable Integer ruleIndex, List<SyntaxTree> children) {
        boolean isLeaf() {
            return children==null || children.isEmpty();
        }
    }

    public static class StackItem implements Comparable<StackItem> {
        @Nullable
        public SyntaxTree syntaxTree;
        @Nullable
        public Integer state;
        // the list given to the constructor is kept as it is - every caller builds it for this item only.
        // Copying it into a new ArrayList cost an ArrayList and an Object[10] per item, almost every item has one prev
        public final List<StackItem> prev;

        public StackItem(@Nullable SyntaxTree syntaxTree, @Nullable Integer state, @Nullable List<StackItem> prev) {
            this.syntaxTree = syntaxTree;
            this.state = state;
            this.prev = prev!=null ? prev : List.of();
        }

        public String toString() {
            if (!prev.isEmpty())
                return String.format("%s.%s", syntaxTree != null ? syntaxTree.symbol : "null", state);
            else {
                return "0";
            }
        }

        @Override
        public int compareTo(StackItem o) {
            final int compare = Integer.compare(
                    this.syntaxTree == null || this.syntaxTree.ruleIndex==null ? 0 : this.syntaxTree.ruleIndex,
                    o.syntaxTree == null || o.syntaxTree.ruleIndex==null ? 0 : o.syntaxTree.ruleIndex);
            return compare;
        }
/*
        @Override
        public int compareTo(StackItem o) {
            final int compare = Integer.compare(
                    this.syntaxTree == null ? 0 : this.syntaxTree.hashCode(),
                    o.syntaxTree == null ? 0 : o.syntaxTree.hashCode());
            return compare!=0 ? compare : Integer.compare(this.state == null ? 0 : this.state, o.state == null ? 0 : o.state);
        }
*/

        public static StackItem startNew() {
            return new StackItem(null, 0, null);
        }

        // every path of depth+1 items down the prev links, bottom first: [bottom, ..., this].
        // One array is filled from the top while walking down and copied out once per complete path - the recursive
        // version copied every partial path at every level, O(depth^2) list copies per path
        public List<List<StackItem>> pop(int depth) {
            final List<List<StackItem>> result = new ArrayList<>();
            final StackItem[] path = new StackItem[depth + 1];
            path[depth] = this;
            collectPaths(this, depth, path, result);
            return result;
        }

        private static void collectPaths(StackItem node, int depth, StackItem[] path, List<List<StackItem>> result) {
            if (depth==0) {
                result.add(Arrays.asList(path.clone()));
                return;
            }
            for (StackItem prev : node.prev) {
                path[depth - 1] = prev;
                collectPaths(prev, depth - 1, path, result);
            }
        }

        public List<StackItem> reduce(
                List<LinkedHashMap<String, List<GlrLr.Action>>> actionGotoTable,
                GlrGrammar.Rule rule,
                @Nullable Function<SyntaxTree, Boolean> reduceValidator) {

            List<StackItem> result = new ArrayList<>();
            int depth = rule.rightSymbols().size();
            for (List<StackItem> path : pop(depth)) {
                final Integer stateIdx = path.getFirst().state;
                if (stateIdx==null) {
                    throw new IllegalStateException("(stateIdx==null)");
                }
                List<GlrLr.Action> gotoActions = actionGotoTable.get(stateIdx).get(rule.leftSymbol());

                // # TODO: probably assert that only 1 goto action and it is 'G'
                for (GlrLr.Action gotoAction : gotoActions ) {
                    if (gotoAction.type()==GlrEnums.ActionType.GOTO) {
                        // exact-size children, built without a stream: the list stays in the result tree for as long as
                        // the caller keeps the tree. Only path[0], the bottom, can be a start item without a tree -
                        // path[1..] are items with a prev, so the former filter(nonNull) never removed anything
                        final List<SyntaxTree> tree;
                        if (path.size()<2) {
                            tree = List.of();
                        }
                        else {
                            final SyntaxTree[] children = new SyntaxTree[path.size() - 1];
                            for (int i = 1; i < path.size(); i++) {
                                children[i - 1] = path.get(i).syntaxTree;
                            }
                            tree = Arrays.asList(children);
                        }
                        SyntaxTree syntaxTree = new SyntaxTree(rule.leftSymbol(), null, rule.index(), tree);
                        if (reduceValidator ==null || reduceValidator.apply(syntaxTree)){
                            var newHead = new StackItem(syntaxTree, gotoAction.state(), List.of(path.getFirst()));
                            result.add(newHead);
                        }
                    }
                }
            }
            return result;
        }

        // the reduction GlrParser uses: the goto table is indexed by symbol id, the paths are walked in one array and each
        // complete path is reduced on the spot, the new items are appended to 'result' - no list per path.
        // The same paths in the same order and the same new items as reduce() above
        void reduce(GlrLr.Action[][][] actions, int leftSymbolId, GlrGrammar.Rule rule,
                    @Nullable Function<SyntaxTree, Boolean> reduceValidator, List<StackItem> result) {
            final int depth = rule.rightSymbols().size();
            final StackItem[] path = new StackItem[depth + 1];
            path[depth] = this;
            reducePaths(this, depth, path, actions, leftSymbolId, rule, reduceValidator, result);
        }

        private static void reducePaths(StackItem node, int depth, StackItem[] path, GlrLr.Action[][][] actions, int leftSymbolId,
                                        GlrGrammar.Rule rule, @Nullable Function<SyntaxTree, Boolean> reduceValidator,
                                        List<StackItem> result) {
            if (depth > 0) {
                for (StackItem prev : node.prev) {
                    path[depth - 1] = prev;
                    reducePaths(prev, depth - 1, path, actions, leftSymbolId, rule, reduceValidator, result);
                }
                return;
            }
            final StackItem bottom = path[0];
            if (bottom.state==null) {
                throw new IllegalStateException("(stateIdx==null)");
            }
            final GlrLr.Action[] gotoActions = leftSymbolId < 0 ? GlrLr.NO_ACTIONS : actions[bottom.state][leftSymbolId];
            for (GlrLr.Action gotoAction : gotoActions) {
                if (gotoAction.type()==GlrEnums.ActionType.GOTO) {
                    // exact-size children; only path[0], the bottom, can be a start item without a tree
                    final List<SyntaxTree> tree;
                    if (path.length < 2) {
                        tree = List.of();
                    }
                    else {
                        final SyntaxTree[] children = new SyntaxTree[path.length - 1];
                        for (int i = 1; i < path.length; i++) {
                            children[i - 1] = path[i].syntaxTree;
                        }
                        tree = Arrays.asList(children);
                    }
                    SyntaxTree syntaxTree = new SyntaxTree(rule.leftSymbol(), null, rule.index(), tree);
                    if (reduceValidator==null || reduceValidator.apply(syntaxTree)) {
                        result.add(new StackItem(syntaxTree, gotoAction.state(), List.of(bottom)));
                    }
                }
            }
        }

        public StackItem shift(GlrToken token, int state) {
            SyntaxTree syntaxTree = new SyntaxTree(token.symbol, token, null, List.of());
            return new StackItem(syntaxTree, state, List.of(this));
        }

        // the leaf of a token is the same for every item which shifts that token, the parser builds it once per token
        public StackItem shift(SyntaxTree leaf, Integer state) {
            return new StackItem(leaf, state, List.of(this));
        }

        public record TreeStateAsKey(@Nullable SyntaxTree syntaxTree, @Nullable Integer state) {}

        public static List<StackItem> merge(List<StackItem> stackItems) {
            final List<StackItem> result = new ArrayList<>(stackItems.size());
            // groups by (syntaxTree, state) in the order of first occurrence. The removed sort was a no-op: merge() gets
            // shifted nodes, their trees are leaves with ruleIndex==null, so compareTo() is always 0.
            // There are few groups - one per state the token is shifted to - so a group is found by a linear search
            // instead of a hash map with a key record and an ArrayList per group, and a group's prev list is built
            // only when a second item joins the group
            final List<List<StackItem>> joinedPrevs = new ArrayList<>(stackItems.size());
            for (StackItem stackItem : stackItems) {
                if (stackItem.syntaxTree==null) {
                    throw new IllegalStateException("(stackItem.syntaxTree==null)");
                }
                if (stackItem.state==null) {
                    throw new IllegalStateException("(stackItem.state==null)");
                }
                final int groupIndex = indexOfGroup(result, stackItem);
                if (groupIndex==-1) {
                    result.add(stackItem);
                    joinedPrevs.add(null);
                    continue;
                }
                List<StackItem> prevs = joinedPrevs.get(groupIndex);
                if (prevs==null) {
                    final List<StackItem> headPrev = result.get(groupIndex).prev;
                    prevs = new ArrayList<>(headPrev.size() + stackItem.prev.size());
                    prevs.addAll(headPrev);
                    joinedPrevs.set(groupIndex, prevs);
                }
                prevs.addAll(stackItem.prev);
            }
            for (int i = 0; i < result.size(); i++) {
                final List<StackItem> prevs = joinedPrevs.get(i);
                if (prevs!=null) {
                    final StackItem head = result.get(i);
                    result.set(i, new StackItem(head.syntaxTree, head.state, prevs));
                }
            }

            return result;
        }

        // the same key as TreeStateAsKey: equal state and equal syntax tree
        private static int indexOfGroup(List<StackItem> heads, StackItem stackItem) {
            for (int i = 0; i < heads.size(); i++) {
                final StackItem head = heads.get(i);
                if (Objects.equals(head.state, stackItem.state) && Objects.equals(head.syntaxTree, stackItem.syntaxTree)) {
                    return i;
                }
            }
            return -1;
        }
    }

}
