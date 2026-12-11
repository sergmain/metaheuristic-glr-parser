/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2026. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrTextTokenPosition;
import ai.metaheuristic.glr.token.GlrToken;
import ai.metaheuristic.glr.token.GlrWordTokenizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Each test drives one hot spot of the parser with an input which is cheap without the bottleneck the test targets
 * and is several times above the timeout with it (exponential or cubic growth, or a dictionary load per call).
 * A timeout here means that bottleneck is back, not that the box is slow.
 */
@Execution(ExecutionMode.CONCURRENT)
public class GlrBottleneckTest {

    private static final String LEFT_RECURSIVE_LIST = """
            S = LIST
            LIST = LIST word
            LIST = word
            """;

    private static final String RIGHT_RECURSIVE_LIST = """
            S = LIST
            LIST = word LIST
            LIST = word
            """;

    private static List<GlrToken> words(int count) {
        List<GlrToken> tokens = new ArrayList<>(count + 1);
        for (int i = 0; i < count; i++) {
            tokens.add(new GlrToken("word", "w" + i));
        }
        tokens.add(new GlrToken(GlrConsts.END_OF_TOKEN_LIST));
        return tokens;
    }

    // the parser isn't anchored to the start of the text, so every span [i..j] of n words is one LIST: n*(n+1)/2 trees
    private static int spans(int n) {
        return n * (n + 1) / 2;
    }

    // a node reduced by the token's lookahead and reduced again by '$' doubled the branches of the stack on every token
    @Test
    public void test_01_leftRecursiveList_eachSpanOnce() {
        GlrParser parser = new GlrParser(GlrGrammarParser.parse(LEFT_RECURSIVE_LIST, "S"));

        List<GlrStack.SyntaxTree> parsed = parser.parse(words(10), false);

        assertEquals(spans(10), parsed.size());
        assertEquals(spans(10), new HashSet<>(parsed).size());
    }

    @Test
    public void test_02_leftRecursiveList_largeInput() {
        GlrParser parser = new GlrParser(GlrGrammarParser.parse(LEFT_RECURSIVE_LIST, "S"));
        List<GlrToken> tokens = words(300);

        List<GlrStack.SyntaxTree> parsed = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> parser.parse(tokens, false));

        assertEquals(spans(300), parsed.size());
    }

    // with right recursion the merged stack node of token #j has j paths down to the bottom of the stack;
    // formatting all of them for the '- STACK:' log, which is off, costs ~n^3/6 String.format() calls
    @Test
    public void test_03_rightRecursiveList_stackIsNotFormattedWhenLogIsOff() {
        GlrParser parser = new GlrParser(GlrGrammarParser.parse(RIGHT_RECURSIVE_LIST, "S"), 0);
        List<GlrToken> tokens = words(600);

        List<GlrStack.SyntaxTree> parsed = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> parser.parse(tokens, false));

        assertEquals(spans(600), parsed.size());
    }

    // GlrAutomation's validator collected every leaf of the reduced subtree on every reduction - O(n^3) for a list -
    // even when the rule has no label to check. Measured for 600 words: 3.3s with it vs 0.4s for the bare parser (test_03)
    @Test
    public void test_04_validator_rulesWithoutLabels() {
        GlrAutomation automation = new GlrAutomation(RIGHT_RECURSIVE_LIST, "S");
        List<GlrToken> tokens = words(1000);

        List<GlrStack.SyntaxTree> parsed = assertTimeoutPreemptively(Duration.ofSeconds(4), () -> automation.parse(tokens));

        assertEquals(spans(1000), parsed.size());
    }

    // the tokenizer matched against text.substring(pos), i.e. copied the rest of the text for every token
    @Test
    public void test_05_tokenizer_largeText() {
        String text = "абв ".repeat(100_000);
        GlrWordTokenizer tokenizer = new GlrWordTokenizer();

        List<GlrToken> tokens = assertTimeoutPreemptively(Duration.ofSeconds(3), () -> tokenizer.tokenize(text));

        assertEquals(100_001, tokens.size());
        GlrToken lastWord = tokens.get(99_999);
        assertEquals("абв", lastWord.inputTerm);
        assertEquals(399_996, ((GlrTextTokenPosition) lastWord.position).start);
        assertEquals(399_999, ((GlrTextTokenPosition) lastWord.position).end);
        assertEquals(GlrConsts.END_OF_TOKEN_LIST, tokens.getLast().symbol);
    }

    // what the tokenizer does with chars no symbol matches: they're skipped, positions are positions in the whole text
    @Test
    public void test_06_tokenizer_unmatchedCharsAreSkipped() {
        List<GlrToken> tokens = new GlrWordTokenizer().tokenize("абв ?? где");

        assertEquals(3, tokens.size());
        assertEquals("абв", tokens.get(0).inputTerm);
        assertEquals(0, ((GlrTextTokenPosition) tokens.get(0).position).start);
        assertEquals(3, ((GlrTextTokenPosition) tokens.get(0).position).end);
        assertEquals("где", tokens.get(1).inputTerm);
        assertEquals(7, ((GlrTextTokenPosition) tokens.get(1).position).start);
        assertEquals(10, ((GlrTextTokenPosition) tokens.get(1).position).end);
        assertEquals(GlrConsts.END_OF_TOKEN_LIST, tokens.get(2).symbol);
    }

    // every GlrMorphologyLexer built its own MorphAnalyzer, i.e. loaded the pymorphy2 dictionaries again
    @Test
    public void test_07_morphologyLexer_dictionariesAreLoadedOnce() {
        new GlrMorphologyLexer();

        List<GlrMorphologyLexer> lexers = assertTimeoutPreemptively(Duration.ofSeconds(3),
                () -> IntStream.range(0, 50).mapToObj(i -> new GlrMorphologyLexer()).toList());

        List<GlrToken> tokens = lexers.getLast().initMorphology(new GlrWordTokenizer().tokenize("пять курток"), GlrTagMapper::map);
        assertEquals("куртка", tokens.get(1).value);
    }

    // getFollowers() walked a left symbol once per rule ending with the symbol: 2^depth for a chain of diamonds
    @Test
    public void test_08_followers_chainOfDiamonds() {
        int depth = 24;
        List<GlrGrammar.Rule> rules = new ArrayList<>();
        rules.add(new GlrGrammar.Rule(0, "@", List.of("S"), false, null, 1.0));
        rules.add(new GlrGrammar.Rule(1, "S", List.of("X0", "end"), false, null, 1.0));
        for (int i = 0; i < depth; i++) {
            rules.add(new GlrGrammar.Rule(rules.size(), "X" + i, List.of("a", "X" + (i + 1)), false, null, 1.0));
            rules.add(new GlrGrammar.Rule(rules.size(), "X" + i, List.of("b", "X" + (i + 1)), false, null, 1.0));
        }
        rules.add(new GlrGrammar.Rule(rules.size(), "X" + depth, List.of("z"), false, null, 1.0));
        GlrGrammar grammar = new GlrGrammar(rules);

        GlrLr.GenerateFollowers generateFollowers = assertTimeoutPreemptively(Duration.ofSeconds(3),
                () -> new GlrLr.GenerateFollowers(grammar));

        assertEquals(List.of("end"), List.copyOf(generateFollowers.followers.get("X" + depth)));
    }

    // the memo of reduced nodes must not drop a different parse of the same span
    @Test
    public void test_09_ambiguousSpan_bothTreesAreKept() {
        GlrParser parser = new GlrParser(GlrGrammarParser.parse("""
                S = X
                X = A b
                X = a B
                A = a
                B = b
                """, "S"));
        List<GlrToken> tokens = List.of(new GlrToken("a"), new GlrToken("b"), new GlrToken(GlrConsts.END_OF_TOKEN_LIST));

        List<GlrStack.SyntaxTree> parsed = parser.parse(tokens, false);

        assertEquals(2, parsed.size());
        assertEquals(Set.of("A b", "a B"), parsed.stream().map(GlrBottleneckTest::symbolsUnderX).collect(Collectors.toSet()));
    }

    private static String symbolsUnderX(GlrStack.SyntaxTree s) {
        return s.children().getFirst().children().stream().map(GlrStack.SyntaxTree::symbol).collect(Collectors.joining(" "));
    }
}
