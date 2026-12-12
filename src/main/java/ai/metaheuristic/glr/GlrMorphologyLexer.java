/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrToken;
import company.evo.jmorphy2.Grammeme;
import company.evo.jmorphy2.MorphAnalyzer;
import company.evo.jmorphy2.ParsedWord;
import company.evo.jmorphy2.ResourceFileLoader;
import lombok.SneakyThrows;

import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.function.Function;

/**
 * @author Sergio Lissner
 * Date: 9/10/2022
 * Time: 7:52 PM
 */
public class GlrMorphologyLexer {

    public static final String DICT_PATH = "/company/evo/jmorphy2/ru/pymorphy2_dicts";

    private final MorphAnalyzer morph;
    // normal form -> dictionary name, looked up only
    private final Map<String, String> dictionary = new HashMap<>();

    public GlrMorphologyLexer() {
        this(null);
    }

    // the dictionaries in order: the first one which has a word wins it (a word in two of them is an error anyway)
    public GlrMorphologyLexer(@Nullable SequencedMap<String, List<String>> dictionaries) {
        this(dictionaries, getDefaultMorphAnalyzer());
    }

    public GlrMorphologyLexer(@Nullable SequencedMap<String, List<String>> dictionaries, MorphAnalyzer morph) {
        this.morph = morph;

        if (dictionaries!=null) {
            List<String> errors = new ArrayList<>();
            for (Map.Entry<String, List<String>> entry : dictionaries.entrySet()) {
                for (String val : entry.getValue()) {
                    String value = normal(val);
                    if (dictionary.putIfAbsent(value, entry.getKey())!=null) {
                        errors.add(String.format("Duplicate value in dictionaries %s and %s", val, value));
                    }
                }
            }
            if (!errors.isEmpty()) {
                throw new RuntimeException("Error:\n"+String.join("\n", errors));
            }
        }
    }

    // building a MorphAnalyzer loads the pymorphy2 dictionaries, that was done for every new GlrMorphologyLexer.
    // After build() MorphAnalyzer is immutable (Tag.Storage is filled by the builders only), parse() only reads,
    // so one instance is shared by every lexer and every thread
    private static final class DefaultMorphAnalyzerHolder {
        private static final MorphAnalyzer INSTANCE = createDefaultMorphAnalyzer();
    }

    private static MorphAnalyzer getDefaultMorphAnalyzer() {
        return DefaultMorphAnalyzerHolder.INSTANCE;
    }

    @SneakyThrows
    private static MorphAnalyzer createDefaultMorphAnalyzer() {
        return new MorphAnalyzer.Builder().cacheSize(0).fileLoader(new ResourceFileLoader(DICT_PATH)).build();
    }

    @SneakyThrows
    private String normal(String word) {
        List<ParsedWord> morphed = morph.parse(word);
        if (!morphed.isEmpty()) {
            return morphed.getFirst().normalForm;
        }
        return word;
    }

    // ex def scan(self, text)
    @SneakyThrows
    public List<GlrToken> initMorphology(
            List<GlrToken> tokensOrigin,
            Function<String, String> mappingFunc
            ) {
        if (tokensOrigin.isEmpty()) {
            return List.of();
        }
        // python's tokens + [END] when the end is missing: the tokens are walked where they are instead of being copied
        // into a new list first, and every token gives exactly one token of the result
        final boolean endPresent = tokensOrigin.getLast().symbol.equals(GlrConsts.END_OF_TOKEN_LIST);
        List<GlrToken> result = new ArrayList<>(tokensOrigin.size() + (endPresent ? 0 : 1));
        for (GlrToken token : tokensOrigin) {
            result.add(morphToken(token, mappingFunc));
        }
        if (!endPresent) {
            result.add(morphToken(new GlrToken(GlrConsts.END_OF_TOKEN_LIST), mappingFunc));
        }
        return result;
    }

    @SneakyThrows
    private GlrToken morphToken(GlrToken token, Function<String, String> mappingFunc) {
        if (token.symbol.equals("word")) {
            String tokenStrValue = GlrUtils.asStringValue(token);
            if (tokenStrValue!=null) {
                List<ParsedWord> morphed = morph.parse(tokenStrValue);
                if (!morphed.isEmpty()) {
                    final ParsedWord parsedWord = morphed.getFirst();
                    String value = parsedWord.normalForm;
                    // one lookup - containsKey() and then get() hashed the word twice
                    final String dictionarySymbol = dictionary.get(value);
                    final String symbol;
                    if (dictionarySymbol!=null) {
                        symbol = dictionarySymbol;
                    }
                    else {
                        final Grammeme pos = morphed.getFirst().tag.POS;
                        final String tag = pos != null ? mappingFunc.apply(pos.value) : null;
                        symbol = tag != null ? tag : token.symbol;
                    }
                    return new GlrToken(symbol, value, token.position, tokenStrValue, parsedWord.tag);
                }
                else {
                    throw new IllegalStateException("morph didn't find word " + token.value);
                }
            }
            else {
                String word = token.value.toString();
                return new GlrToken(token.symbol, token.value, token.position, word, null);
            }
        }
        else if ((token.symbol.equals("class"))) {
            String symbol = "word";
            String value = "<class="+token.value.getClass().getSimpleName()+'>';
            return new GlrToken(symbol, token.value, token.position, value, null);
        }
        else {
            if (!(token.value instanceof String strValue)) {
                throw new IllegalStateException("(!(token.getValue() instanceof String strValue))");
            }
            return new GlrToken(token.symbol, strValue, token.position, token.value.toString(), null);
        }
    }
}
