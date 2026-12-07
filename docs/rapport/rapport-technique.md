# Rapport technique — Le dîner des philosophes en microservices

> Projet de Master Informatique. Livrables de la section 7 du sujet : code source (dépôt Git), rapport technique (ce document), tests et résultats.

---

## 1. Objectif et démarche
Le projet étudie le partage de ressources entre processus concurrents **distribués**. On part d'une situation sans conflit, on introduit un coordinateur naïf puis correct, on le supprime au profit d'un protocole distribué, on le compare à un outil industriel, puis on valorise l'ensemble par les tests, le calcul distribué et le DevOps.

Le travail a été mené **chronologiquement**, partie par partie, chacune partant de la précédente.

| Étape | Partie | Résultat principal |
|---|---|---|
| `partie-0-socle` | — | Monorepo Maven, horloge de Lamport, CI |
| `partie-1-philosophes-gates` | 1 | Philosophes et moniteur avec historique Lamport et tableau de bord |
| `partie-2-superviseur-naif` | 2 | Superviseur naïf et **8 failles démontrées** par des tests |
| `partie-3.1-sans-verrou` | 3.1 | Condition de course démontrée en concurrence |
| `partie-3.2-avec-verrou` | 3.2 | Section critique, tout ou rien, équité par ancienneté |
| `partie-3.3-jetons` | 3.3 | **Protocole distribué par jetons** (sans coordinateur) |
| `partie-3.4-zookeeper` | 3.4 | Verrous ZooKeeper et **comparaison chiffrée** |
| `partie-4-tests` | 4 | Résilience (WireMock, injection de pannes, Testcontainers), couverture, TLA+ |
| `partie-5-master-worker` | 5 | Degrés et accessibilité distribués, pannes, performances |
| `partie-6-devops` | 6 | Docker, Kafka, Kubernetes, CI/CD, Prometheus/Grafana, **redémarrage sûr** |
| `partie-7-rapport` | 7 | Ce rapport |


---

## 2. Architecture

### 2.1 Vue d'ensemble
```
                         ┌────────────────────────┐
     événements (Kafka)  │     monitor-service    │  tableau de bord, historique Lamport,
   ┌────────────────────►│  (oracle, Jain, alertes)│  oracle d'exclusion mutuelle
   │                     └────────────────────────┘
   │
┌──┴───────────────┐   HTTP (protocole par jetons, 3.3)   ┌──────────────────┐
│ philosopher-0..4 │◄────────────────────────────────────►│ philosopher-…    │
│  boucle + Strategy│                                     └──────────────────┘
│  Master/Worker (5)│── HTTP (2, 3.1, 3.2) ──► supervisor-service (table des fourchettes)
└──┬───────────────┘── TCP (3.4) ────────────► ZooKeeper (verrous distribués)
   │
   └── /actuator/prometheus ◄── Prometheus ◄── Grafana
```

### 2.2 Modules
| Module | Rôle | Classes clés |
|---|---|---|
| `common` | Contrat partagé | `PhilosopherEvent`, `EventType`, `LamportClock`, `Forks` |
| `graph-core` | Algorithmes de graphe en Java pur | `Graph` (CSR), `Degrees`, `Reachability` |
| `monitor-service` | Observation | `MonitorService`, `EventController`, `DashboardController`, `KafkaEventListener`, `MonitorMetrics` |
| `supervisor-service` | Coordinateur central | `NaiveForkTable`, `LockedForkTable`, `GrantAudit`, `ForkController` |
| `philosopher-service` | Un philosophe (N instances) | `PhilosopherLoop`, `ForkStrategy` et ses 5 implémentations, `TokenProtocol`, `ProtocolActor`, `HttpTransport`, `ZookeeperForkStrategy`, `MasterService`, `WorkerController`, `ChaosFilter` |
| `integration-tests` | Tests de plusieurs services réels | `TestCluster`, `Partie*IT`, bancs de mesure |

### 2.3 Choix structurants
1. **Un seul service philosophe, plusieurs stratégies** (patron *Strategy*, ADR 0002). La boucle penser → faim → manger est commune ; `philosopher.strategy` choisit `spoiled`, `naive`, `supervisor`, `token` ou `zookeeper`. Toutes les solutions sont comparées avec la même boucle, les mêmes événements et les mêmes métriques.
2. **Événements émis aux bons moments** : `EATING` après l'obtention des fourchettes, `DONE` avant leur restitution. L'intervalle observé est inclus dans la détention réelle, ce qui donne un oracle sans fausse alerte.
3. **Protocole en trois couches** (ADR 0003) : automate pur, puis acteur à un seul thread, puis transport. Le même code tourne en production et sur un réseau simulé hostile.
4. **Configuration par service** (`philosopher.yml`, `monitor.yml`, `supervisor.yml`) : plusieurs services peuvent tourner dans la même JVM de test.

### 2.4 Technologies
| Domaine | Technologie | Version |
|---|---|---|
| Langage et framework | Java, Spring Boot (Web, Thymeleaf, Actuator) | 21, 3.5.16 |
| Construction | Maven (Wrapper), multi-module | 3.9.11 |
| Résilience | Resilience4j (Retry, CircuitBreaker) | 2.2.0 |
| Coordination | Apache ZooKeeper et Curator | 3.9, 5.9.0 |
| Messagerie | Apache Kafka (KRaft), Spring for Apache Kafka | 4.1 |
| Tests | JUnit 5, AssertJ, Mockito, MockMvc, Awaitility, WireMock, Testcontainers, curator-test, spring-kafka-test, JaCoCo | — |
| Conteneurs | Docker, Docker Compose | — |
| Orchestration | Kubernetes (Kustomize), kind en CI | ≥ 1.28 |
| CI/CD | GitHub Actions, GHCR | — |
| Supervision | Micrometer, Prometheus, Grafana, journaux JSON ECS | 3.5, 12.1 |
| Vérification formelle | TLA+ / TLC | 1.8 |

---

## 3. Partie 1 — Philosophes gâtés et moniteur
- N instances indépendantes, avec des durées aléatoires. Les événements portent l'**horloge de Lamport** du philosophe.
- Le moniteur range l'historique **par horloge de Lamport**, remet en ordre et signale les événements arrivés en retard, détecte les enchaînements impossibles (événement perdu), calcule l'**indice de Jain** et le nombre maximal de mangeurs simultanés, et signale les attentes anormales.
- **Point d'analyse** : sans message entre philosophes, l'horloge n'est qu'un compteur local. L'ordre global (Lamport, id) est cohérent mais arbitraire entre philosophes. Il devient **causal** en partie 3.3, car l'horloge est partagée avec le protocole.
- Résultat : 5 philosophes mangent jusqu'à 5 à la fois, sans aucune anomalie.

## 4. Partie 2 — Superviseur naïf : recensement des failles
Les tests de `NaiveSupervisorFlawsTest` sont **verts quand la faille est démontrée**.

| # | Faille | Démonstration |
|---|---|---|
| 1 | TOCTOU | « Disponible » est déjà faux au moment de prendre |
| 2 | Condition de course | 4 requêtes simultanées : plusieurs obtiennent la même fourchette |
| 3 | Interblocage | Tous tiennent leur gauche ; attente circulaire |
| 4 | Restitution par un tiers | Acceptée ; un autre obtient la fourchette pendant que le propriétaire mange |
| 5 | Attribution non contrôlée | P0 prend la fourchette 3 |
| 6 | Panne d'un détenteur | Fourchette jamais libérée (pas de bail) |
| 7 | Réessai non idempotent | Le propriétaire se voit refuser sa propre fourchette |
| 8 | Famine | Sans file d'attente, le plus lent ne mange presque jamais |

Avec de vrais services, le système **finit en interblocage**, détecté par le moniteur (`Partie2SuperviseurNaifIT`).

## 5. Parties 3.1 et 3.2 — Section critique
- **3.1** : demander les deux fourchettes d'un coup supprime la *détention et attente* (plus d'interblocage). Mais sans verrou, la décision « vérifier puis réserver » n'est pas atomique : Tomcat exécute les requêtes en parallèle sur un contrôleur singleton. La violation est observée à la fois par l'auditeur du superviseur et par l'oracle du moniteur.
- **3.2** : `LockedForkTable` place la section critique sous `ReentrantLock` (avec `try/finally`), en tout ou rien. Elle corrige les failles 1, 2, 3, 4, 5, 7 et 8 :
  - **la famine** est traitée par une **règle d'ancienneté** : une demande refusée reçoit un ticket, et personne ne la double sur ses fourchettes ;
  - les demandes en attente **expirent** (`waiting-ttl-ms`) pour qu'un philosophe arrêté ne bloque pas ses voisins.
- **Limite** : le verrou est un objet Java et ne protège qu'**une** instance du superviseur, d'où les parties 3.3 et 3.4.

## 6. Partie 3.3 — Protocole distribué par jetons
### 6.1 Conception
- Un **jeton par fourchette** ; au départ, Pi détient celui de Fi. Les jetons sont **versionnés**.
- **Faim** : diffusion de `REQUEST(from, seq, ts Lamport, fourchettes)`. Chacun mémorise les demandes, triées par (ts, from) : un ordre total, le même partout.
- **Cession** : après chaque événement, un philosophe qui ne mange pas envoie chaque jeton à la **plus ancienne** demande qui le veut, **même s'il a faim** (préemption par ancienneté).
- **Repas** dès que l'on détient tous ses jetons ; **fin** : diffusion de `RELEASE`, puis cession.
- **Règle d'attribution** : `ring` ({Fi, Fi+1}) ou `random` (deux fourchettes **quelconques**). Le protocole est correct pour n'importe quelle paire.

### 6.2 Correction (résumé)
- **Exclusion mutuelle** : un jeton unique par fourchette, envoyé puis oublié, et les doublons rejetés par leur version.
- **Pas d'interblocage** : la plus ancienne demande n'attend que des jetons libres, des mangeurs, ou des plus jeunes qui doivent céder.
- **Pas de famine** : grâce à Lamport, toute nouvelle demande est plus récente qu'une demande déjà connue de tous.

### 6.3 Implémentation
- `TokenProtocol` est un automate **non synchronisé**, exécuté par `ProtocolActor` (**un seul thread**) : aucune course, et un comportement déterministe.
- `HttpTransport` utilise **un canal par pair** (ordre FIFO, un pair mort ne bloque pas les autres), une **retransmission jusqu'au succès** (Resilience4j `Retry`, délai exponentiel) et un **coupe-circuit** par pair.
- Résultats : la simulation hostile (désordre, 50 % de doublons, coupure réseau) donne 0 violation, avec Jain = 1,000 et **≈ 9,9 messages par repas** depuis le correctif de relecture (≈ 11 avant).

### 6.4 Relecture indépendante
Le protocole a été soumis à une relecture **adverse** : ≈ 1,1 million d'exécutions aléatoires du vrai code et une exploration exhaustive d'un modèle (≈ 500 millions d'états).
- **Confirmé** : sûreté, absence d'interblocage, absence de famine (si chaque message finit par être livré).
- **Trouvé et corrigé** :
  - une **circulation sans fin** des jetons derrière des demandes périmées : les jetons transportent désormais les RELEASE connus ;
  - un philosophe **arrêté pendant qu'il attend** gardait sa demande active : ajout de `cancel()` ;
  - des refus 4xx retransmis indéfiniment ;
  - une spécification TLA+ qui ne s'analysait pas ;
  - une fenêtre de vulnérabilité pendant la réintégration : porte 503, et attente de tous les pairs.
- Chaque contre-exemple est devenu un **test de non-régression** (`TokenReviewRegressionTest`, `HttpTransportResilienceTest`).

## 7. Partie 3.4 — ZooKeeper et comparaison
- La recette Curator `InterProcessMutex` donne un verrou par fourchette, sous forme de znodes **éphémères séquentiels** (une file FIFO par fourchette) ; les deux verrous sont pris dans l'**ordre croissant** (Havender).
- Mesures sur le même scénario :

| Stratégie | Repas/s | Attente moy. (ms) | Attente max (ms) | Jain |
|---|---|---|---|---|
| Superviseur verrouillé (3.2) | 52,1 | 44 | 140 | 1,000 |
| Jetons (3.3) | 54,8 | 40 | 144 | 1,000 |
| ZooKeeper (3.4) | **66,2** | **24** | 119 | 0,996 |

- **Analyse** : ZooKeeper attend par notification (*watch*), alors que le superviseur fait interroger en boucle. Les jetons égalent le superviseur **sans point central**, mais coûtent O(N) messages par repas.
- **Pannes** :
  - jetons : un philosophe qui meurt en mangeant **bloque ses voisins** ;
  - ZooKeeper : la session expire et **libère les fourchettes automatiquement**, avec un piège démontré : l'ancien détenteur croit encore les avoir, d'où les *fencing tokens*.

## 8. Partie 4 — Tests
### 8.1 Stratégie
| Niveau | Outils | Exemples |
|---|---|---|
| Unitaire | JUnit 5, AssertJ, Mockito | 11 règles du protocole ; horloge de Lamport ; moniteur |
| Tranche web | `@WebMvcTest`, MockMvc | codes 200/202/400/409 |
| Simulation | réseau simulé | désordre, doublons, coupure, panne d'un détenteur |
| Concurrence | latches, barrières, `@RepeatedTest` | 5 demandes simultanées × 20 ; 5 × 300 repas |
| Intégration | contextes Spring réels, Awaitility, `TestingServer`, Kafka embarqué | 5 philosophes et un moniteur par partie |
| Résilience | WireMock, `ChaosFilter`, Testcontainers | pair lent, 503, connexion coupée, coupe-circuit, ZooKeeper figé |
| Bout en bout | Docker Compose, kind (CI), `smoke-test.sh` | tous mangent, 0 violation |
| Formel | TLA+ / TLC | sûreté et vivacité, N = 3 |

### 8.2 Résultats
`./mvnw verify` : **138 tests exécutés, 0 échec** (plus 2 bancs de mesure à la demande).

| Couverture des tests unitaires | Instructions | Branches |
|---|---|---|
| `TokenProtocol` | 96 % | 80 % |
| `HttpTransport` | 96 % | 83 % |
| `MonitorService` | 94 % | 82 % |
| `monitor-service` (module) | 92 % | 82 % |

### 8.3 Ce que les tests prouvent et ce qu'ils ne prouvent pas (4.5)
- Les tests **réfutent** : ils peuvent trouver une violation de l'exclusion mutuelle, jamais prouver son absence pour toutes les exécutions.
- La **vivacité** (« finira par manger ») porte sur un futur infini : un test fini ne peut que l'**indiquer**.
- L'**équité** est **mesurée** (indice de Jain), pas garantie.
- La **vérification formelle** (`docs/tla/TokenProtocol.tla`) explore **tous** les entrelacements pour N = 3, avec désordre et doublons, mais seulement pour une configuration **bornée**.

## 9. Partie 5 — Master–Worker sur un graphe
- **Degrés** : partitionnement **par arcs**, chaque arc dans un seul bloc ; le Master additionne **un** résultat par tâche (`putIfAbsent`). Il n'y a **aucun double comptage**, même pour les arcs entre partitions.
- **Pannes** : délai par tâche, réattribution (exécution spéculative), résultats tardifs **ignorés** (le premier gagne). Les tâches sont sans état et déterministes, donc les relancer est sûr.
- **Accessibilité** : **BFS synchronisé par niveaux** (modèle BSP) sur des partitions de sommets ; une partition dont le Worker meurt est rechargée ailleurs.
- **Performances** : la version distribuée est **10 à 20 fois plus lente** que le calcul séquentiel (au mieux ×1,36 avec 2 Workers). Le calcul d'un degré coûte quelques nanosecondes par arc, sa transmission en JSON bien plus. La part non parallélisable domine (loi d'Amdahl), sur une seule machine à 4 cœurs. Pour que la distribution paie, il faut des données **déjà présentes** chez les Workers, un calcul plus coûteux par octet, un format binaire et de vraies machines.

## 10. Partie 6 — DevOps
- **Docker** : une image commune, utilisateur non root, jar construit par Maven. **Compose** lance 11 conteneurs : Kafka, ZooKeeper, le moniteur, le superviseur, 5 philosophes, Prometheus et Grafana.
- **Kafka** (KRaft) pour les événements, avec clé = philosophe. Le moniteur reprend à son offset après un arrêt, **sans perte** (testé).
- **Kubernetes** : philosophes en **StatefulSet** (identité stable, identifiant = numéro du pod) avec Service headless, sondes Actuator.
- **CI/CD** : tests, puis **déploiement sur kind** avec test de fumée, puis publication sur GHCR.
- **Supervision** : métriques Micrometer, Prometheus et un tableau de bord Grafana ; journaux JSON.
- **Incident réel rejoué** (voir la section 11) : crash, réintégration, régénération.

## 11. Difficultés rencontrées et solutions
| Difficulté | Cause | Solution |
|---|---|---|
| Plusieurs services dans une même JVM de test lisaient le même `application.yml` | Un seul `application.yml` sur le classpath | `spring.config.name` propre à chaque service |
| `server.port=0` ignoré dans les tests | Les propriétés « par défaut » sont écrasées par le `.yml` | Passer les réglages en arguments de ligne de commande, fusionnés dans une `Map` |
| Rendre une condition de course **observable** | Fenêtre de quelques nanosecondes | `race-window-ms` qui élargit la fenêtre, sans créer le bug |
| Doublons de jetons dus aux retransmissions | Livraison « au moins une fois » | Versions de jetons, numéros de demande |
| Concurrence à l'intérieur du protocole | Messages reçus sur plusieurs threads Tomcat | Modèle **acteur** |
| Faux conflits possibles dans l'oracle du moniteur | Événements retardés dans le réseau | Ne comparer que des intervalles terminés, émettre EATING et DONE aux bons moments |
| Métrique Grafana vide | Une jauge Prometheus ne peut pas finir par `_total` | Renommage en `monitor_meals` |
| **Philosophe redémarré : risque de double jeton** (découvert en déploiement réel) | Redémarrage sans mémoire, jeton initial recréé | Horloge initialisée à l'heure, **réintégration** auprès des pairs (porte 503 et attente de tous les pairs), **régénération** par l'opérateur (ADR 0006) |
| **Circulation sans fin des jetons** (trouvée par la relecture) | Des RELEASE retardés laissent des demandes périmées attirer les jetons | Les jetons transportent les RELEASE connus de l'expéditeur |
| **Philosophe arrêté pendant qu'il attend** (trouvé par la relecture) | Sa demande restait active ; servie, elle bloquait ses jetons | `TokenProtocol.cancel()` sur interruption |
| Accélération décevante en partie 5 | La communication domine le calcul | Analyse d'Amdahl et pistes (localité des données) |
| `TimeLimiter` du TP Resilience4j sans effet sur un appel synchrone | Il n'agit que sur des `CompletableFuture` | Délais de lecture du client HTTP, délais de tâche du Master |

## 12. Limites et perspectives
- **Protocole par jetons** : la perte d'un jeton (crash du détenteur) exige une **décision humaine** pour être levée sans risque. C'est intrinsèque à l'asynchrone (on ne distingue pas un mort d'un lent). ZooKeeper l'automatise.
- **Liste des pairs statique**, donc pas d'ajout de philosophe à chaud.
- **Pas d'authentification** des messages du protocole : un `POST /protocol/token` forgé créerait une fourchette. Il faudrait une `NetworkPolicy`, du TLS mutuel ou des jetons signés.
- **Superviseur** : point de défaillance unique, et non réplicable tel quel.
- **Vérification formelle** limitée à N = 3 ; pas de preuve pour N quelconque (il faudrait TLAPS).
- **Mesures de performance** locales : à refaire sur un vrai cluster.
- **Pistes** :
  - jetons persistés et protocole d'élection pour régénérer automatiquement ;
  - *fencing tokens* côté ZooKeeper ;
  - BFS bidirectionnel ;
  - format binaire (Protobuf) pour le Master–Worker ;
  - alertes Prometheus (Alertmanager) sur `monitor_anomalies`.

## 13. Utilisation de l'intelligence artificielle (section 8.2 du sujet)
Un assistant d'IA a été utilisé pour proposer une architecture, du code, des tests et de la documentation. Conformément au sujet, chaque choix a été relu, compris et testé par l'équipe, qui doit pouvoir l'expliquer, le justifier et le reproduire sans l'outil.

---

## Annexe A — API des services
| Service | Méthode et chemin | Rôle |
|---|---|---|
| moniteur | `POST /api/events` | Recevoir un événement (HTTP) |
| moniteur | `GET /api/state`, `GET /api/events?philosopher=&limit=` | Vue d'ensemble, historique Lamport |
| moniteur | `GET /` | Tableau de bord |
| superviseur | `GET /forks`, `GET /forks/{id}` | État, disponibilité |
| superviseur | `POST /forks/{id}/take`, `/release` (`?philosopher=`) | Partie 2 |
| superviseur | `POST /forks/acquire`, `/forks/release` (JSON) | Parties 3.1 et 3.2 |
| philosophe | `GET /api/status`, `POST /api/start`, `/api/stop` | État et pilotage |
| philosophe | `POST /protocol/request`, `/token`, `/release` ; `GET /protocol/state` | Protocole par jetons |
| philosophe | `POST /protocol/regenerate/{f}` | Régénération d'un jeton perdu (opérateur) |
| philosophe | `POST /master/degree`, `/master/reachability` | Rôle Master |
| philosophe | `POST /worker/degree`, `/worker/bfs/partition`, `/worker/bfs/expand` | Rôle Worker |
| philosophe | `GET` / `POST /chaos` | Injection de pannes (si activée) |
| tous | `/actuator/health/{liveness,readiness}`, `/actuator/prometheus` | Supervision |

## Annexe B — Commandes utiles
- Tous les tests :
  ```bash
  ./mvnw verify
  ```
- Banc comparatif des stratégies :
  ```bash
  ./mvnw verify -pl integration-tests -am -Dit.test=ComparaisonStrategiesIT -Dbenchmark=true -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false
  ```
- Banc du Master–Worker :
  ```bash
  ./mvnw verify -pl integration-tests -am -Dit.test=GraphBenchmarkIT -Dbenchmark=true -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false
  ```
- Système complet :
  ```bash
  ./mvnw package -DskipTests && docker compose up -d --build
  ```
- Test de fumée :
  ```bash
  ./deploy/smoke-test.sh http://localhost:8080 5 3
  ```
- Kubernetes :
  ```bash
  kubectl apply -k deploy/k8s
  ```
