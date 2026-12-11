/*
 * License: Apache 2.0
 * Metaheuristic project - https://github.com/sergmain?tab=projects&type=classic
 * Copyright (c) 2022. Sergio Lissner
 *
 */

package ai.metaheuristic.glr;

import ai.metaheuristic.glr.token.GlrToken;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * @author Sergio Lissner
 * Date: 9/10/2022
 * Time: 2:19 PM
 */
public class GlrAutomation {

    public final GlrParser parser;
    private final GlrGrammar grammar;
    // [ruleIndex] - the rule has at least one label value to check
    private final boolean[] rulesWithLabels;
    // the regexes of this grammar's 'regex' labels, compiled when the automation is built. A small map local to the
    // automation instead of the global cache in GlrLabels: its key set is closed - exactly the grammar's regexes - so
    // nothing is ever evicted or compiled later, and after the constructor it is only read (no lock, no CAS).
    // An invalid regex now fails the constructor instead of the first parse() which reaches it
    private final LinkedHashMap<String, Pattern> regexes;
    // GlrLabels.LABELS_CHECK with 'regex' bound to the precompiled patterns
    private final Map<String, Function<GlrLabels.LabelCheck, Boolean>> labelChecks;

    public GlrAutomation( String grammarText, String start) {
        this(grammarText, start, 0);
    }

    public GlrAutomation( String grammarText, String start, int log_level) {
        this.grammar = GlrGrammarParser.parse(grammarText, start);
        this.parser = new GlrParser(grammar, log_level);
        this.rulesWithLabels = initRulesWithLabels(grammar);
        this.regexes = compileRegexes(grammar);
        this.labelChecks = initLabelChecks(regexes);
    }

    private static LinkedHashMap<String, Pattern> compileRegexes(GlrGrammar grammar) {
        final LinkedHashMap<String, Pattern> result = new LinkedHashMap<>();
        for (GlrGrammar.Rule rule : grammar.rules) {
            if (rule.params()==null) {
                continue;
            }
            for (Map<String, List<Object>> params : rule.params()) {
                final List<Object> regexValues = params==null ? null : params.get(GlrEnums.Labels.regex.label);
                if (regexValues==null) {
                    continue;
                }
                for (Object regexValue : regexValues) {
                    if (regexValue instanceof String regex) {
                        result.computeIfAbsent(regex, GlrLabels::compilePattern);
                    }
                }
            }
        }
        return result;
    }

    private static Map<String, Function<GlrLabels.LabelCheck, Boolean>> initLabelChecks(Map<String, Pattern> regexes) {
        final Map<String, Function<GlrLabels.LabelCheck, Boolean>> result = new HashMap<>(GlrLabels.LABELS_CHECK);
        result.put(GlrEnums.Labels.regex.label,
                labelCheck -> labelCheck.value()!=null && GlrLabels.regex_label(regexes.get(labelCheck.value()), labelCheck));
        return result;
    }

    // a rule without any label value is always valid. Knowing it upfront spares collecting every token
    // of the reduced subtree on every reduction of such a rule
    private static boolean[] initRulesWithLabels(GlrGrammar grammar) {
        boolean[] result = new boolean[grammar.rules.size()];
        for (int i = 0; i < result.length; i++) {
            final List<Map<String, List<Object>>> params = grammar.rules.get(i).params();
            result[i] = params!=null && params.stream()
                    .anyMatch(p -> p!=null && p.values().stream().anyMatch(v -> v!=null && !v.isEmpty()));
        }
        return result;
    }

    private static void collectChildren(LinkedHashSet<GlrToken> list, GlrStack.SyntaxTree syntaxTree) {
        if (syntaxTree.token()!=null) {
            list.add(syntaxTree.token());
        }
        if (syntaxTree.children()!=null && !syntaxTree.children().isEmpty()) {
            for (GlrStack.SyntaxTree child : syntaxTree.children()) {
                collectChildren(list, child);
            }
        }
    }

    private static boolean validator(GlrGrammar grammar, boolean[] rulesWithLabels,
                                     Map<String, Function<GlrLabels.LabelCheck, Boolean>> labelChecks, GlrStack.SyntaxTree syntaxTree) {
        if (syntaxTree.ruleIndex() == null) {
            return true;
        }
        if (!rulesWithLabels[syntaxTree.ruleIndex()]) {
            return true;
        }
        GlrGrammar.Rule rule = grammar.rules.get(syntaxTree.ruleIndex());
        LinkedHashSet<GlrToken> set = new LinkedHashSet<>();
        for (GlrStack.SyntaxTree child : syntaxTree.children()) {
            collectChildren(set, child);
        }
        syntaxTree.children().stream()
                .map(GlrStack.SyntaxTree::token)
                .collect(Collectors.toCollection(()->set));

        List<GlrToken> tokens = new ArrayList<>(set);

        for (int i = 0; i < tokens.size(); i++) {
            GlrToken token = tokens.get(i);
            if (rule.params()==null || rule.params().size()<=i) {
                continue;
            }
            Map<String, List<Object>> params = rule.params().get(i);
            for (Map.Entry<String, List<Object>> entry : params.entrySet()) {
                String labelKey = entry.getKey();
                List<Object> labelValues = entry.getValue();
                for (Object labelValue : labelValues) {
                    if (!(labelValue instanceof String labelValueStr)) {
                        throw new IllegalStateException("(!(labelValue instanceof String))");
                    }
                    if (token==null) {
                        return false;
                    }
                    GlrLabels.LabelCheck labelCheck = new GlrLabels.LabelCheck(labelValueStr, tokens, i);
                    boolean ok = labelChecks.getOrDefault(labelKey, (v)->false).apply(labelCheck);
                    if (!ok) {
                        // #print 'Label failed: %s=%s for #%s in %s' % (labelKey, labelValue, i, tokens)
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public List<GlrStack.SyntaxTree> parse(List<GlrToken> tokens) {
        return parse(tokens, false);
    }

    private List<GlrStack.SyntaxTree> parse(List<GlrToken> tokens, boolean fullMath) {
        return parser.parse(tokens, fullMath, (syntaxTree) -> validator(grammar, rulesWithLabels, labelChecks, syntaxTree));
    }
}


