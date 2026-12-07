package fr.philo.supervisor.table;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Auditeur indépendant de la table des fourchettes : c'est l'<b>oracle</b> des tests.
 *
 * <p>Il note qui CROIT détenir chaque fourchette : un philosophe la détient à partir du moment où le
 * superviseur lui a répondu "accordé", et jusqu'à ce qu'il la rende lui-même. Si deux philosophes
 * croient détenir la même fourchette en même temps, l'exclusion mutuelle est violée.
 *
 * <p>Contrairement à la table naïve, l'auditeur est correctement synchronisé : on ne peut pas
 * vérifier un code bogué avec un outil lui-même bogué.
 */
public class GrantAudit {

    private final Map<Integer, Set<Integer>> holders = new HashMap<>();
    private final List<String> violations = new ArrayList<>();

    public synchronized void granted(int fork, int philosopher) {
        Set<Integer> current = holders.computeIfAbsent(fork, k -> new TreeSet<>());
        current.add(philosopher);
        if (current.size() > 1) {
            violations.add("Fourchette " + fork + " détenue en même temps par les philosophes " + current);
        }
    }

    public synchronized void released(int fork, int philosopher) {
        Set<Integer> current = holders.get(fork);
        if (current != null) {
            current.remove(philosopher);
        }
    }

    public synchronized int violationCount() {
        return violations.size();
    }

    public synchronized List<String> violations() {
        return List.copyOf(violations);
    }

    /** Qui croit détenir quoi : fourchette → philosophes. */
    public synchronized Map<Integer, Set<Integer>> holders() {
        Map<Integer, Set<Integer>> copy = new HashMap<>();
        holders.forEach((fork, set) -> copy.put(fork, Set.copyOf(set)));
        return copy;
    }

    public synchronized void reset() {
        holders.clear();
        violations.clear();
    }
}
