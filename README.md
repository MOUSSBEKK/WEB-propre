# Le dîner des philosophes en microservices

Projet de Master Informatique : du comportement naïf à l'exclusion mutuelle distribuée, puis au calcul Master–Worker et au DevOps.

## Prérequis
- **Java 21** (`java -version`)
- Maven n'est **pas** nécessaire : le dépôt contient le **Maven Wrapper** (`./mvnw`, ou `mvnw.cmd` sous Windows).

## Construire et tester
```bash
./mvnw verify
```

## Organisation du code
| Module | Rôle | Port par défaut |
|---|---|---|
| `common` | Contrat partagé : `PhilosopherEvent`, `EventType`, `LamportClock`, `Forks` | — |
| `graph-core` | Algorithmes de graphe en Java pur (degrés, accessibilité) | — |
| `monitor-service` | Reçoit les événements, reconstruit l'historique, tableau de bord | 8080 |
| `philosopher-service` | Un philosophe (on en lance N) | 8081 et suivants |
| `supervisor-service` | Superviseur central des fourchettes (parties 2, 3.1, 3.2) | 8090 |
| `integration-tests` | Tests qui démarrent plusieurs vrais services ensemble | — |

## Lancer tout le système (Docker Compose)
Prérequis : Docker.
```bash
./mvnw package -DskipTests
```
```bash
docker compose up -d --build
```
Tableau de bord du moniteur : http://localhost:8080 · Prometheus : http://localhost:9090 · Grafana : http://localhost:3000.

**Toutes les routes de l'API, testables en un clic** : http://localhost:8080/swagger-ui.html. Le menu « Select a definition », en haut à droite, passe du moniteur au superviseur et à chacun des 5 philosophes. L'en-tête de la page donne aussi le plan de tous les ports, avec des liens.
Pour changer de stratégie (`token` par défaut, `zookeeper`, `supervisor`, `naive`, `spoiled`) :
```bash
STRATEGY=zookeeper docker compose up -d --force-recreate
```
Sur Kubernetes :
```bash
kubectl apply -k deploy/k8s
```

## Documentation
| Fichier | Description |
|---|---|
| [`docs/rapport/rapport-technique.md`](docs/rapport/rapport-technique.md) | **Rapport technique** (livrable) |
| [`docs/tla/`](docs/tla/) | Spécification TLA+ du protocole par jetons |
