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
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static ai.metaheuristic.glr.GlrEnums.ActionType.*;

/**
 * @author Sergio Lissner
 * Date: 9/10/2022
 * Time: 10:47 PM
 */
public class GlrParser {

    private static final int NO_SYMBOL = -1;

    public void log(int level, String pattern) {
        log(level, pattern, null);
    }

    public void logList(int level, String pattern, @Nullable Supplier<List<Object>> objectsFunc) {
        if (objectsFunc==null) {
            log(level, pattern);
        }
        else {
            log(level, pattern, () -> objectsFunc.get().toArray(new Object[0]));
        }
    }
    public void log(int level, String pattern, @Nullable Supplier<Object[]> objectsFunc) {
        if (level <= logLevel) {
            if (objectsFunc!=null) {
                System.out.printf(pattern, objectsFunc.get());
            }
            else {
                System.out.printf(pattern);
            }
            System.out.println();
        }
    }

    public record NodeAndAction(GlrStack.StackItem node, GlrLr.Action action) {}

    public List<NodeAndAction> getByActionType(List<GlrStack.StackItem> nodes, GlrToken token, GlrEnums.ActionType actionType) {
        List<NodeAndAction> result = new ArrayList<>();
        forEachAction(nodes, symbolId(token.symbol), actionType, (node, action) -> result.add(new NodeAndAction(node, action)));
        return result;
    }

    private void forEachAction(List<GlrStack.StackItem> nodes, int symbolId, GlrEnums.ActionType actionType,
                               BiConsumer<GlrStack.StackItem, GlrLr.Action> consumer) {
        for (GlrStack.StackItem node : nodes) {
            for (GlrLr.Action action : actionsOf(node, symbolId)) {
                if (action.type()==actionType) {
                    consumer.accept(node, action);
                }
            }
        }
    }

    private GlrLr.Action[] actionsOf(GlrStack.StackItem node, int symbolId) {
        if (node.state==null) {
            throw new IllegalStateException("(node.state==null)");
        }
        return symbolId==NO_SYMBOL ? GlrLr.NO_ACTIONS : actions[node.state][symbolId];
    }

    private boolean hasReduce(Integer state, int lookaheadId, int ruleIndex) {
        for (GlrLr.Action action : actions[state][lookaheadId]) {
            if (action.type()==REDUCE && action.ruleIndex()!=null && action.ruleIndex()==ruleIndex) {
                return true;
            }
        }
        return false;
    }

    private int symbolId(String symbol) {
        return symbolIds.getOrDefault(symbol, NO_SYMBOL);
    }

    public final GlrGrammar grammar;
    private final int logLevel;
    public final List<LinkedHashMap<String, List<GlrLr.Action>>> actionGotoTable;

    // actionGotoTable with the symbols as int ids: the symbol of a token is looked up once per token, then every node
    // takes its actions by index - a String-keyed map lookup per node per pass was ~36% of the parser's CPU
    private final Map<String, Integer> symbolIds;
    // [state][symbolId] -> actions, GlrLr.NO_ACTIONS when there are none
    private final GlrLr.Action[][][] actions;
    // [ruleIndex] -> symbol id of the rule's left symbol, for the goto after a reduction
    private final int[] leftSymbolIds;

    public GlrParser(GlrGrammar grammar) {
        this(grammar, 0);
    }

    public GlrParser(GlrGrammar grammar, int logLevel) {
        this.grammar = grammar;
        this.actionGotoTable = GlrLr.generateActionGotoTable(grammar);
        this.logLevel = logLevel;

        this.symbolIds = new HashMap<>();
        for (LinkedHashMap<String, List<GlrLr.Action>> row : actionGotoTable) {
            for (String symbol : row.keySet()) {
                symbolIds.putIfAbsent(symbol, symbolIds.size());
            }
        }
        this.actions = new GlrLr.Action[actionGotoTable.size()][][];
        for (int state = 0; state < actions.length; state++) {
            final GlrLr.Action[][] row = new GlrLr.Action[symbolIds.size()][];
            Arrays.fill(row, GlrLr.NO_ACTIONS);
            for (Map.Entry<String, List<GlrLr.Action>> entry : actionGotoTable.get(state).entrySet()) {
                row[symbolIds.get(entry.getKey())] = entry.getValue().toArray(GlrLr.NO_ACTIONS);
            }
            actions[state] = row;
        }
        this.leftSymbolIds = new int[grammar.rules.size()];
        for (int i = 0; i < leftSymbolIds.length; i++) {
            leftSymbolIds[i] = symbolId(grammar.rules.get(i).leftSymbol());
        }
    }

    public List<GlrStack.SyntaxTree> parse(List<GlrToken> reduceByTokens, boolean fullMath) {
        return parse(reduceByTokens, fullMath, null);
    }

    public List<GlrStack.SyntaxTree> parse(
            List<? extends GlrToken> reduceByTokensParams, boolean fullMath, @Nullable Function<GlrStack.SyntaxTree, Boolean> reduceValidator) {

        // the arguments of the log calls are lambdas - each one an allocation even when the log is off
        final boolean logOn = logLevel >= 1;
        List<GlrStack.StackItem> acceptedNodes = new ArrayList<>();
        final int endOfTokenListId = symbolId(GlrConsts.END_OF_TOKEN_LIST);
        // a start item has no tree, state 0 and no prev - nothing tells two of them apart, so one serves every token
        final GlrStack.StackItem start = GlrStack.StackItem.startNew();

        List<GlrStack.StackItem> current = fullMath
                ? new ArrayList<>(List.of(start))
                : new ArrayList<>();
        for (int tokenIndex = 0; tokenIndex < reduceByTokensParams.size(); tokenIndex++) {
            GlrToken token = reduceByTokensParams.get(tokenIndex);

            if (logOn) {
                logList(1, "\nTOKEN: %s", ()->List.of(token));
            }
            final int tokenSymbolId = symbolId(token.symbol);

            // the lookaheads the token is reduced by, as symbol ids: the token itself, then END_OF_TOKEN_LIST
            final int passes;
            final int firstLookahead;
            final int secondLookahead;
            if (!fullMath) {
                final boolean inGrammar = grammar.terminals.contains(token.symbol);
                if ( !inGrammar) {
                    log(1, "- Not in grammar, interpret as end of stream");
                }

                // # If not full match on each token we assume rule may start or end
                current.add(start);
                if (!GlrConsts.END_OF_TOKEN_LIST.equals(token.symbol)) {
                    passes = inGrammar ? 2 : 1;
                    firstLookahead = inGrammar ? tokenSymbolId : endOfTokenListId;
                    secondLookahead = inGrammar ? endOfTokenListId : NO_SYMBOL;
                }
                else {
                    passes = inGrammar ? 1 : 0;
                    firstLookahead = tokenSymbolId;
                    secondLookahead = NO_SYMBOL;
                }
            }
            else {
                passes = 1;
                firstLookahead = tokenSymbolId;
                secondLookahead = NO_SYMBOL;
            }

            for (int pass = 0; pass < passes; pass++) {
                final int lookahead = pass==0 ? firstLookahead : secondLookahead;
                // reducing a node by a rule gives the same result for any lookahead. Every node which is in 'current'
                // when the second pass starts went through the first pass, so a rule it was reduced by under the first
                // lookahead isn't applied to it again - that second, identical reduction ended up as a duplicated
                // syntax tree in the result. There are two passes at most: the token, then END_OF_TOKEN_LIST
                final int previousLookahead = pass==0 ? NO_SYMBOL : firstLookahead;
                // the items a level reduces to are appended to 'current' and are the next level, so a level is a range
                // of 'current': no copy of 'current' per pass and no list per level
                int levelStart = 0;
                int levelEnd = current.size();
                boolean firstLevel = true;
                while (levelStart < levelEnd) {
                    for (int i = levelStart; i < levelEnd; i++) {
                        final GlrStack.StackItem node = current.get(i);
                        for (GlrLr.Action action : actionsOf(node, lookahead)) {
                            if (action.type()!=REDUCE) {
                                continue;
                            }
                            if (action.ruleIndex() == null) {
                                throw new IllegalStateException("(action.ruleIndex()==null)");
                            }
                            final int ruleIndex = action.ruleIndex();
                            // only the nodes of the first level went through the previous pass
                            if (firstLevel && previousLookahead!=NO_SYMBOL && hasReduce(node.state, previousLookahead, ruleIndex)) {
                                continue;
                            }
                            GlrGrammar.Rule rule = grammar.rules.get(ruleIndex);
                            // - REDUCE: (word.10) by (#11: Symbol =
                            if (logOn) {
                                logList(1, "- REDUCE: (%s) by (%s)", ()->List.of(node, GlrUtils.formatRule(rule)));
                            }
                            final int reducedFrom = current.size();
                            node.reduce(actions, leftSymbolIds[ruleIndex], rule, reduceValidator, current);
                            if (logOn) {
                                for (int k = reducedFrom; k < current.size(); k++) {
                                    final GlrStack.StackItem n = current.get(k);
                                    logList(1, "     %s", ()->List.of(GlrUtils.formatStackItem(n, "     ")));
                                }
                            }
                        }
                    }
                    firstLevel = false;
                    levelStart = levelEnd;
                    levelEnd = current.size();
                }
                for (GlrStack.StackItem node : current) {
                    for (GlrLr.Action action : actionsOf(node, lookahead)) {
                        if (action.type()==ACCEPT) {
                            if (logOn) {
                                logList(1, "- ACCEPT: (%s)", ()->List.of(node));
                            }
                            acceptedNodes.add(node);
                        }
                    }
                }
            }
            // one leaf of the token, shared by every item which shifts it
            final GlrStack.SyntaxTree leaf = new GlrStack.SyntaxTree(token.symbol, token, null, List.of());
            final List<GlrStack.StackItem> shiftedNodes = new ArrayList<>();
            for (GlrStack.StackItem node : current) {
                for (GlrLr.Action action : actionsOf(node, tokenSymbolId)) {
                    if (action.type()!=SHIFT) {
                        continue;
                    }
                    if (action.state()==null) {
                        throw new IllegalStateException("(action.state()==null)");
                    }
                    var shiftedNode = node.shift(leaf, action.state());
                    if (logOn) {
                        logList(1, "- SHIFT: (%s) to (%s)  =>  %s", ()->List.of(node, action.state(), shiftedNode));
                    }
                    shiftedNodes.add(shiftedNode);
                }
            }
            current = GlrStack.StackItem.merge(shiftedNodes);
            if (logOn) {
                log(1, "\n- STACK:");
                for (GlrStack.StackItem node : current) {
                    // formatStackItem() walks every path of the stack down to its bottom - only when the log is on
                    logList(1, "    %s", ()->List.of(GlrUtils.formatStackItem(node, "    ")));
                }
            }
        }
        log(1, "\n--------------------\nACCEPTED:");
        // exact size and mutable, filled while the accepted nodes are checked - no stream over them
        final List<GlrStack.SyntaxTree> result = new ArrayList<>(acceptedNodes.size());
        for (GlrStack.StackItem node : acceptedNodes) {
            if (node.syntaxTree == null) {
                throw new IllegalStateException("(node.syntax_tree==null)");
            }
            if (logOn) {
                logList(1, "%s", ()->List.of(GlrUtils.formatSyntaxTree(node.syntaxTree)));
            }
            result.add(node.syntaxTree);
        }
        return result;
    }
}
