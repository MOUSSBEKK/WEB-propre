package fr.philo.philosopher.graph;

import fr.philo.graph.Degrees;
import fr.philo.graph.Reachability;
import fr.philo.philosopher.graph.GraphMessages.ExpandResult;
import fr.philo.philosopher.graph.GraphMessages.ExpandTask;
import fr.philo.philosopher.graph.GraphMessages.PartitionLoad;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Client HTTP du Master vers les Workers. Les délais de connexion et de lecture sont des filets de
 * sécurité ; le vrai délai par tâche est géré par le Master ({@code philosopher.graph.task-timeout-ms}).
 */
public class WorkerClient {

    private final RestClient client;

    public WorkerClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public Degrees.Partial degree(String worker, Degrees.Chunk chunk) {
        return client.post().uri(worker + "/worker/degree").contentType(MediaType.APPLICATION_JSON)
                .body(chunk).retrieve().body(Degrees.Partial.class);
    }

    public void load(String worker, String jobId, Reachability.Partition partition) {
        client.post().uri(worker + "/worker/bfs/partition").contentType(MediaType.APPLICATION_JSON)
                .body(new PartitionLoad(jobId, partition)).retrieve().toBodilessEntity();
    }

    public int[] expand(String worker, String jobId, int partition, int[] frontier) {
        ExpandResult result = client.post().uri(worker + "/worker/bfs/expand").contentType(MediaType.APPLICATION_JSON)
                .body(new ExpandTask(jobId, partition, frontier)).retrieve().body(ExpandResult.class);
        return result == null ? new int[0] : result.successors();
    }

    public void forget(String worker, String jobId) {
        client.delete().uri(worker + "/worker/jobs/{jobId}", jobId).retrieve().toBodilessEntity();
    }
}
