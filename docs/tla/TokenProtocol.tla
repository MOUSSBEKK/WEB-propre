---------------------------- MODULE TokenProtocol ----------------------------
(***************************************************************************)
(* Spécification TLA+ du protocole par jetons de la partie 3.3,            *)
(* fidèle à TokenProtocol.java, correctif de la relecture compris (les     *)
(* jetons transportent les RELEASE connus de leur expéditeur ; sans ce     *)
(* correctif, des jetons peuvent circuler sans fin et l'espace d'états est *)
(* infini).                                                                *)
(*                                                                         *)
(* Réseau modélisé : asynchrone, AUCUN ordre de livraison, et des          *)
(* DOUBLONS possibles (un message déjà envoyé, même déjà livré, peut être  *)
(* relivré, comme après une retransmission HTTP). Les philosophes          *)
(* demandent à chaque repas DEUX FOURCHETTES QUELCONQUES (choix            *)
(* non déterministe), ce qui couvre aussi la règle de la table ronde.      *)
(*                                                                         *)
(* Le model checker TLC explore TOUS les entrelacements possibles pour une *)
(* petite configuration (voir TokenProtocol.cfg).                          *)
(***************************************************************************)
EXTENDS Integers, FiniteSets, Bags, TLC   \* Integers (et non Naturals) : NoReq utilise -1

CONSTANTS N,        \* nombre de philosophes (= nombre de fourchettes)
          MaxMeals, \* repas par philosophe (borne l'exploration)
          MaxDup    \* nombre maximal de doublons injectés par le réseau

Procs == 0..(N-1)
Forks == 0..(N-1)
Pairs == {s \in SUBSET Forks : Cardinality(s) = 2}
NoReq == [from |-> -1, seq |-> 0, ts |-> 0, forks |-> {}]

VARIABLES clock,   \* horloge de Lamport de chaque philosophe
          state,   \* "thinking", "hungry" ou "eating"
          myReq,   \* demande en cours de chaque philosophe
          seq,     \* numéro de la dernière demande de chaque philosophe
          meals,   \* repas terminés
          has,     \* has[p][f] : p détient le jeton de la fourchette f
          ver,     \* ver[p][f] : version du jeton f détenu par p
          known,   \* known[p][f] : plus grande version de f vue par p
          pending, \* demandes connues de p
          lastRel, \* lastRel[p][q] : dernière demande terminée de q connue de p
          msgs,    \* messages en transit (multi-ensemble)
          sent,    \* tous les messages déjà envoyés (pour injecter des doublons)
          dups     \* nombre de doublons déjà injectés

vars == <<clock, state, myReq, seq, meals, has, ver, known, pending, lastRel, msgs, sent, dups>>

Max(a, b) == IF a > b THEN a ELSE b

(* Priorité : (ts, from, seq) dans l'ordre lexicographique — comme TokenMessages.PRIORITY *)
Older(r1, r2) == \/ r1.ts < r2.ts
                 \/ (r1.ts = r2.ts /\ r1.from < r2.from)
                 \/ (r1.ts = r2.ts /\ r1.from = r2.from /\ r1.seq < r2.seq)

Wanting(p, f) == {r \in pending[p] : f \in r.forks}
Oldest(S) == CHOOSE r \in S : \A o \in S : o = r \/ Older(r, o)

(* Tous les messages ont la même forme (champs inutilisés à 0 ou {}). *)
NoRel == [q \in Procs |-> 0]
Msg(type, to, from, s, ts, forks, fork, v, rel) ==
    [type |-> type, to |-> to, from |-> from, seq |-> s, ts |-> ts, forks |-> forks, fork |-> fork, v |-> v, rel |-> rel]
AsReq(m) == [from |-> m.from, seq |-> m.seq, ts |-> m.ts, forks |-> m.forks]

Send(set) == /\ msgs' = msgs (+) SetToBag(set)
             /\ sent' = sent \cup set

Init == /\ clock = [p \in Procs |-> 0]
        /\ state = [p \in Procs |-> "thinking"]
        /\ myReq = [p \in Procs |-> NoReq]
        /\ seq = [p \in Procs |-> 0]
        /\ meals = [p \in Procs |-> 0]
        /\ has = [p \in Procs |-> [f \in Forks |-> f = p]]   \* Pi détient le jeton de Fi
        /\ ver = [p \in Procs |-> [f \in Forks |-> 0]]
        /\ known = [p \in Procs |-> [f \in Forks |-> 0]]
        /\ pending = [p \in Procs |-> {}]
        /\ lastRel = [p \in Procs |-> [q \in Procs |-> 0]]
        /\ msgs = EmptyBag
        /\ sent = {}
        /\ dups = 0

(* Règle 1 : avoir faim, diffuser une demande horodatée *)
Hungry(p) ==
    /\ state[p] = "thinking" /\ meals[p] < MaxMeals
    /\ \E S \in Pairs :
         LET r == [from |-> p, seq |-> seq[p] + 1, ts |-> clock[p] + 1, forks |-> S]
         IN /\ clock' = [clock EXCEPT ![p] = @ + 1]
            /\ seq' = [seq EXCEPT ![p] = @ + 1]
            /\ myReq' = [myReq EXCEPT ![p] = r]
            /\ pending' = [pending EXCEPT ![p] = @ \cup {r}]
            /\ state' = [state EXCEPT ![p] = "hungry"]
            /\ Send({Msg("req", q, p, r.seq, r.ts, S, 0, 0, NoRel) : q \in Procs \ {p}})
    /\ UNCHANGED <<meals, has, ver, known, lastRel, dups>>

(* Règle 3 : céder le jeton f à la plus ancienne demande qui le veut, si ce n'est pas la mienne *)
Give(p, f) ==
    /\ has[p][f] /\ state[p] # "eating"
    /\ Wanting(p, f) # {}
    /\ LET r == Oldest(Wanting(p, f)) IN
         /\ r.from # p
         /\ has' = [has EXCEPT ![p][f] = FALSE]
         /\ known' = [known EXCEPT ![p][f] = ver[p][f] + 1]
         /\ clock' = [clock EXCEPT ![p] = @ + 1]
         \* Correctif de la relecture : le jeton transporte les RELEASE connus de l'expéditeur.
         /\ Send({Msg("tok", r.from, p, 0, clock[p] + 1, {}, f, ver[p][f] + 1, lastRel[p])})
    /\ UNCHANGED <<state, myReq, seq, meals, ver, pending, lastRel, dups>>

(* Règle 4 : manger avec tous ses jetons (et aucun plus ancien connu ne les veut) *)
Eat(p) ==
    /\ state[p] = "hungry"
    /\ \A f \in myReq[p].forks : has[p][f] /\ Oldest(Wanting(p, f)) = myReq[p]
    /\ state' = [state EXCEPT ![p] = "eating"]
    /\ UNCHANGED <<clock, myReq, seq, meals, has, ver, known, pending, lastRel, msgs, sent, dups>>

(* Règle 5 : fin du repas, diffusion de RELEASE *)
Done(p) ==
    /\ state[p] = "eating"
    /\ state' = [state EXCEPT ![p] = "thinking"]
    /\ meals' = [meals EXCEPT ![p] = @ + 1]
    /\ pending' = [pending EXCEPT ![p] = @ \ {myReq[p]}]
    /\ lastRel' = [lastRel EXCEPT ![p][p] = myReq[p].seq]
    /\ clock' = [clock EXCEPT ![p] = @ + 1]
    /\ myReq' = [myReq EXCEPT ![p] = NoReq]
    /\ Send({Msg("rel", q, p, myReq[p].seq, clock[p] + 1, {}, 0, 0, NoRel) : q \in Procs \ {p}})
    /\ UNCHANGED <<seq, has, ver, known, dups>>

(* Règle 2 : réception (dans n'importe quel ordre) *)
RecvReq(p, m) ==
    LET r == AsReq(m) IN
    /\ m.type = "req"
    /\ IF r.seq <= lastRel[p][r.from] \/ r \in pending[p]
       THEN UNCHANGED <<pending, lastRel>>                         \* doublon ou demande terminée
       ELSE /\ pending' = [pending EXCEPT ![p] =
                    {o \in @ : ~(o.from = r.from /\ o.seq < r.seq)} \cup {r}]
            /\ lastRel' = [lastRel EXCEPT ![p][r.from] = Max(@, r.seq - 1)]
    /\ UNCHANGED <<has, ver, known>>

RecvTok(p, m) ==
    LET merged == [q \in Procs |-> Max(lastRel[p][q], m.rel[q])] IN
    /\ m.type = "tok"
    \* Même un doublon apporte les RELEASE connus de l'expéditeur : on oublie les demandes périmées.
    /\ lastRel' = [lastRel EXCEPT ![p] = merged]
    /\ pending' = [pending EXCEPT ![p] = {o \in @ : o.seq > merged[o.from]}]
    /\ IF m.v <= known[p][m.fork]
       THEN UNCHANGED <<has, ver, known>>                          \* doublon rejeté par sa version
       ELSE /\ has' = [has EXCEPT ![p][m.fork] = TRUE]
            /\ ver' = [ver EXCEPT ![p][m.fork] = m.v]
            /\ known' = [known EXCEPT ![p][m.fork] = m.v]

RecvRel(p, m) ==
    /\ m.type = "rel"
    /\ lastRel' = [lastRel EXCEPT ![p][m.from] = Max(@, m.seq)]
    /\ pending' = [pending EXCEPT ![p] = {o \in @ : ~(o.from = m.from /\ o.seq <= m.seq)}]
    /\ UNCHANGED <<has, ver, known>>

Receive(p) ==
    \E m \in BagToSet(msgs) :
        /\ m.to = p
        /\ msgs' = msgs (-) SetToBag({m})
        /\ clock' = [clock EXCEPT ![p] = Max(@, m.ts) + 1]
        /\ (RecvReq(p, m) \/ RecvTok(p, m) \/ RecvRel(p, m))
        /\ UNCHANGED <<state, myReq, seq, meals, sent, dups>>

(* Le réseau relivre un message déjà envoyé (retransmission), même s'il a déjà été livré *)
Duplicate ==
    /\ dups < MaxDup
    /\ \E m \in sent : msgs' = msgs (+) SetToBag({m})
    /\ dups' = dups + 1
    /\ UNCHANGED <<clock, state, myReq, seq, meals, has, ver, known, pending, lastRel, sent>>

Finished == \A p \in Procs : meals[p] = MaxMeals /\ state[p] = "thinking"

Next == \/ \E p \in Procs : Hungry(p) \/ Eat(p) \/ Done(p) \/ Receive(p)
        \/ \E p \in Procs, f \in Forks : Give(p, f)
        \/ Duplicate
        \/ (Finished /\ BagCardinality(msgs) = 0 /\ UNCHANGED vars)   \* fin normale (pas un interblocage)

Fairness == \A p \in Procs : /\ WF_vars(Hungry(p)) /\ WF_vars(Eat(p)) /\ WF_vars(Done(p))
                             /\ WF_vars(Receive(p))
                             /\ \A f \in Forks : WF_vars(Give(p, f))

Spec == Init /\ [][Next]_vars /\ Fairness

---------------------------------------------------------------------------
(* PROPRIÉTÉS DE SÛRETÉ (invariants) *)

(* Deux philosophes ne mangent jamais avec la même fourchette *)
MutualExclusion == \A f \in Forks :
    Cardinality({p \in Procs : state[p] = "eating" /\ f \in myReq[p].forks}) <= 1

(* Un jeton n'est jamais détenu par deux philosophes, malgré les doublons *)
TokenUniqueness == \A f \in Forks : Cardinality({p \in Procs : has[p][f]}) <= 1

(* Un mangeur détient bien tous ses jetons *)
EatersHoldTokens == \A p \in Procs : state[p] = "eating" => \A f \in myReq[p].forks : has[p][f]

(* PROPRIÉTÉS DE VIVACITÉ (sous équité faible) *)

(* Pas de famine : tout philosophe affamé finit par manger *)
NoStarvation == \A p \in Procs : (state[p] = "hungry") ~> (state[p] = "eating")

(* Pas d'interblocage global : tout le monde finit tous ses repas *)
Termination == <>Finished
=============================================================================
