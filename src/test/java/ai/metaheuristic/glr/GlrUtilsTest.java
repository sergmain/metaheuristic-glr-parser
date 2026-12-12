/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrToken;
import ai.metaheuristic.glr.token.IndexPosition;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Sergio Lissner
 * Date: 9/19/2022
 * Time: 1:45 PM
 */
public class GlrUtilsTest {

    private static final UtilsForTesing.StringHolder STR_17 = new UtilsForTesing.StringHolder("17");
    private static final UtilsForTesing.StringHolder STR_SEPTEMBER = new UtilsForTesing.StringHolder("сентября");


    private static final LinkedHashMap<String, List<String>> dictionaries = new LinkedHashMap<>(Map.of(
            "MONTH",  List.of("январь", "сентябрь"))
    );

    private static final String SIMPLE_GRAMMAR = """
        S = word<regex=(\\d{1,2})> MONTH
        """;

    // a symbol with two label keys
    @Test
    public void test_formatSymbol_twoLabelKeys() {
        Map<String, List<Object>> labels = new LinkedHashMap<>();
        labels.put("gram", List.of("NOUN"));
        labels.put("regex", List.of("^x$"));
        GlrGrammar.Rule rule = new GlrGrammar.Rule(1, "S", List.of("noun"), false, List.of(labels), 1.0);

        assertEquals("noun<gram=NOUN, regex=^x$>", GlrUtils.formatSymbol(rule, 0, "noun"));
    }

    // after 'x' both A and B can be reduced on the same lookahead: one cell, two actions
    @Test
    public void test_formatActionGotoTable_cellWithTwoActions() {
        GlrGrammar grammar = GlrGrammarParser.parse("""
            S = A
            S = B
            A = x
            B = x
            """, "S");
        List<Map<String, List<GlrLr.Action>>> actionTable = GlrLr.generateActionGotoTable(grammar);

        String table = GlrUtils.format_action_goto_table(actionTable);
        assertTrue(table.contains("R3, R4"), table);
    }

    @Test
    public void test_57() {
        List<GlrToken> rawTokens = List.of(
                new GlrToken("word", "17", new IndexPosition(1), "", null),
                new GlrToken("word", STR_SEPTEMBER, new IndexPosition(3), "", null),
                new GlrToken(GlrConsts.END_OF_TOKEN_LIST)
        );

        GlrMorphologyLexer lexer = new GlrMorphologyLexer(dictionaries);
        List<GlrToken> tokens = lexer.initMorphology(rawTokens, GlrTagMapper::map);

        GlrAutomation automation = new GlrAutomation(SIMPLE_GRAMMAR, "S");
        List<GlrStack.SyntaxTree> parsed = automation.parse(tokens);


        String ss = "";
        for (GlrStack.SyntaxTree syntaxTree : parsed) {
            String s = GlrUtils.formatSyntaxTree(syntaxTree);
            System.out.println(s);
            ss += s;
        }


        assertFalse(ss.contains("StringHolder"));
    }
}
