/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrToken;
import ai.metaheuristic.glr.token.GlrWordTokenizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Sergio Lissner
 * Date: 9/14/2022
 * Time: 10:21 AM
 */
@Execution(ExecutionMode.CONCURRENT)
public class GlrParserTest {

    public static final LinkedHashMap<String, List<String>> dictionaries = new LinkedHashMap<>(Map.of(
            "CLOTHES",  List.of("куртка", "пальто", "шубы"),
            "NUMBER", List.of("пять")
    ));

    private static final String SIMPLE_GRAMMAR = """
        
        S = NUMBER adj<agr-gnc=1> CLOTHES
        S = NUMBER CLOTHES adj<agr-gnc=-1>
        """;

    // TODO P5 2022-09-19 this will be disabled until Parser&Co be fixed
    // 2026-12-11: what was disabled is 'rules with more than 2 right symbols' - GlrGrammarParser.parse() threw for them
    // (the check is commented out there since). Both rules below have 3 right symbols and work, so the test is on again
    @Test
    public void test_55() {
        String text = "на вешалке висят пять красивых курток и старая шуба, а также одно пальто серое";

        GlrTokenizer glrTokenizer = new GlrWordTokenizer();
        GlrMorphologyLexer lexer = new GlrMorphologyLexer(dictionaries);
        final List<GlrToken> rawTokens = glrTokenizer.tokenize(text);
        List<GlrToken> tokens = lexer.initMorphology(rawTokens, GlrTagMapper::map);

        GlrAutomation automation = assertDoesNotThrow(()->new GlrAutomation(SIMPLE_GRAMMAR, "S"));
        List<GlrStack.SyntaxTree> parsed = automation.parse(tokens);

        // only 'пять красивых курток' has a NUMBER; 'одно' in 'одно пальто серое' is an adj
        assertEquals(1, parsed.size());
        GlrStack.SyntaxTree st0 = parsed.getFirst();
        assertEquals(3, st0.children().size());
        assertEquals("NUMBER", st0.children().get(0).symbol());
        assertEquals("пять", st0.children().get(0).token().value);
        assertEquals("adj", st0.children().get(1).symbol());
        assertEquals("красивый", st0.children().get(1).token().value);
        assertEquals("CLOTHES", st0.children().get(2).symbol());
        assertEquals("куртка", st0.children().get(2).token().value);
    }


}
