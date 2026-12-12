/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Sergio Lissner
 * Date: 9/10/2022
 * Time: 9:09 PM
 */
public class GlrGrammar {

    public record Rule(int index, String leftSymbol, List<String> rightSymbols,
                       boolean commit, @Nullable List<Map<String, List<Object>>> params, double weight){}

    public final List<Rule> rules = new ArrayList<>();
    // looked up only - the indexes of a symbol's rules are in the rules' order
    public final Map<String, List<Integer>> rulesForSymbol;
    private final Set<String> symbols;
    // looked up and walked in no particular order
    public final Set<String> nonterminals;
    public final Set<String> terminals;

    public GlrGrammar(Rule ... rules) {
        this(Arrays.stream(rules).toList());
    }
    public GlrGrammar(List<Rule> rules) {
        this.rules.addAll(rules);

        this.rulesForSymbol = new HashMap<>();
        // the index of the loop, python's enumerate(): rules.indexOf(rule) searched the list for every rule
        for (int i = 0; i < this.rules.size(); i++) {
            rulesForSymbol.computeIfAbsent(this.rules.get(i).leftSymbol, o->new ArrayList<>()).add(i);
        }
        this.symbols = new HashSet<>(allSymbols());
        this.symbols.add(GlrConsts.END_OF_TOKEN_LIST);
        this.nonterminals = this.rules.stream().map(o->o.leftSymbol).collect(Collectors.toCollection(HashSet::new));
        this.terminals = symbols.stream().filter(o->!nonterminals.contains(o)).collect(Collectors.toCollection(HashSet::new));
    }

    public List<String> allSymbols() {
        List<String> set = new ArrayList<>();
        for (Rule rule : rules) {
            set.add(rule.leftSymbol);
            set.addAll(rule.rightSymbols);
        }
        return set;
    }
}
