/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

// the tokens GlrAutomation's validator checks the labels of a reduced rule against
@Execution(ExecutionMode.CONCURRENT)
public class GlrAutomationTest {

    private static GlrStack.SyntaxTree leaf(GlrToken token) {
        return new GlrStack.SyntaxTree(token.symbol, token, null, List.of());
    }

    private static GlrStack.SyntaxTree node(String symbol, GlrStack.SyntaxTree... children) {
        return new GlrStack.SyntaxTree(symbol, null, 1, List.of(children));
    }

    @Test
    public void test_collectTokens_leavesOnly() {
        GlrToken a = new GlrToken("a");
        GlrToken b = new GlrToken("b");

        assertEquals(List.of(a, b), GlrAutomation.collectTokens(node("S", leaf(a), leaf(b))));
    }

    // a nonterminal child contributes its leaves, depth-first, and a null at the very end
    @Test
    public void test_collectTokens_nonterminalChild() {
        GlrToken a = new GlrToken("a");
        GlrToken b = new GlrToken("b");
        GlrToken c = new GlrToken("c");
        GlrToken d = new GlrToken("d");

        assertEquals(Arrays.asList(a, b, c, d, null),
                GlrAutomation.collectTokens(node("S", node("N", leaf(a), node("M", leaf(b))), leaf(c), node("K", leaf(d)))));
    }

    // GlrToken has no equals(): only the very same instance counts as a repeat
    @Test
    public void test_collectTokens_sameTokenInstanceTwice() {
        GlrToken t = new GlrToken("t");
        GlrToken equalButAnother = new GlrToken("t");

        assertEquals(List.of(t, equalButAnother), GlrAutomation.collectTokens(node("S", leaf(t), leaf(t), leaf(equalButAnother))));
    }
}
