# Image d'exécution d'UN microservice du projet (le même Dockerfile sert pour les trois).
#
# Le jar est construit AVANT, par Maven (./mvnw package), en local ou dans la CI :
# "on construit une fois, on empaquette chaque service". L'image ne contient que le JRE et le jar.
#
#   ./mvnw package -DskipTests
#   docker build --build-arg MODULE=philosopher-service -t philo/philosopher-service .
#
FROM eclipse-temurin:21-jre

ARG MODULE
WORKDIR /app

# Ne jamais exécuter un service en root dans un conteneur.
RUN groupadd --system app && useradd --system --gid app --no-create-home app

COPY ${MODULE}/target/${MODULE}-*-exec.jar /app/app.jar

USER app
# Dans un conteneur, chaque service écoute sur 8080 : c'est Docker (ou Kubernetes) qui associe
# un port de la machine hôte (-p 8081:8080) — comme dans le TP "instances et Docker".
ENV SERVER_PORT=8080
EXPOSE 8080

# MaxRAMPercentage : la JVM dimensionne son tas selon la mémoire du CONTENEUR, pas de la machine.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
