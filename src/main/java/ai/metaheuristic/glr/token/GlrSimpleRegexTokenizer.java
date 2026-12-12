/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr.token;

import ai.metaheuristic.glr.GlrConsts;
import ai.metaheuristic.glr.GlrTokenizer;
import ai.metaheuristic.glr.exceptions.GlrTokenizerException;

import org.jspecify.annotations.Nullable;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.regex.Pattern.*;

/**
 * @author Sergio Lissner
 * Date: 9/15/2022
 * Time: 9:58 PM
 */
public class GlrSimpleRegexTokenizer implements GlrTokenizer {
    // discard: the symbol's tokens are dropped - known per group, so no set is hashed per token
    private record SymbolGroup(String symbol, int group, boolean discard) {}

    private final Pattern re;
    private final LinkedHashSet<String> discardSymbols;
    private final LinkedHashSet<String> symbols;
    private final LinkedHashSet<String> allSymbols = new LinkedHashSet<>();
    // index of the named group of every symbol, in the order of allSymbols
    private final List<SymbolGroup> symbolGroups;

    // the order of symbolRegexDict is the order of the alternatives of the regex: the first symbol which matches wins
    public GlrSimpleRegexTokenizer(
            SequencedMap<String, String> symbolRegexDict, @Nullable List<String> discardSymbols) {
        this(symbolRegexDict, discardSymbols, CASE_INSENSITIVE | MULTILINE | UNICODE_CASE);
    }

    @SuppressWarnings("WeakerAccess")
    public GlrSimpleRegexTokenizer(
            SequencedMap<String, String> symbolRegexDict, @Nullable List<String> discardSymbols,
            int regex_flags) {
        List<String> patterns = new ArrayList<>();
        for (Map.Entry<String, String> entry : symbolRegexDict.entrySet()) {
            String symbol = entry.getKey();
            String regex = entry.getValue();
            if (regex.contains("(?<")) {
                throw new GlrTokenizerException(String.format("Invalid regex %s for symbol %s", regex, symbol));
            }
            patterns.add(String.format("(?<%s>%s)", symbol, regex));
        }
        this.re = Pattern.compile(String.join("|", patterns), regex_flags);

        this.discardSymbols = discardSymbols == null ? new LinkedHashSet<>() : new LinkedHashSet<>(discardSymbols);
        this.symbols = symbolRegexDict.keySet().stream().filter(o -> !this.discardSymbols.contains(o)).collect(Collectors.toCollection(LinkedHashSet::new));
        this.allSymbols.addAll(this.discardSymbols);
        this.allSymbols.addAll(this.symbols);
        final Map<String, Integer> namedGroups = this.re.namedGroups();
        this.symbolGroups = this.allSymbols.stream().map(o -> new SymbolGroup(o, namedGroups.get(o), this.discardSymbols.contains(o))).toList();
    }

    public List<GlrToken> tokenize(String text) {
        List<GlrToken> items = new ArrayList<>();
        int pos = 0;

        // one matcher for the whole text. region(pos, ...) keeps the semantic of matching against text.substring(pos) -
        // '^', '\b' and look-behind don't see the text before pos - without copying the rest of the text for every token
        final Matcher m = re.matcher(text);
        while (true) {
            m.region(pos, text.length());
            if (!m.find()) {
                break;
            }
            pos = m.end();

            String tokname = null;
            int tokgroup = -1;
            boolean discard = false;
            for (SymbolGroup symbolGroup : symbolGroups) {
                if (m.start(symbolGroup.group) != -1) {
                    tokname = symbolGroup.symbol;
                    tokgroup = symbolGroup.group;
                    discard = symbolGroup.discard;
                    break;
                }
            }

            if (discard) {
                continue;
            }
            if (tokname == null) {
                throw new RuntimeException("Can't find any group, name: ");
            }
            String tokvalue = m.group(tokgroup);
            items.add(new GlrToken(tokname, tokvalue, new GlrTextTokenPosition(m.start(), m.end()), tokvalue, null));
        }
        items.add(new GlrToken(GlrConsts.END_OF_TOKEN_LIST, "", new GlrTextTokenPosition(text.length(), -1), "", null));

        if (pos != text.length()) {
            String msg = String.format("tokenizer stopped at pos %d of %d in \"%s\" at \"%s\"",
                    pos, text.length(), text, "[" + text.substring(pos) + "]");
            throw new RuntimeException(msg);
        }
        return items;
    }
}
