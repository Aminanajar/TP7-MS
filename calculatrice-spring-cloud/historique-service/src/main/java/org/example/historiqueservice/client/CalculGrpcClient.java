
package org.example.historiqueservice.client;

import com.exemple.calcul.grpc.CalculGrpc;
import com.exemple.calcul.grpc.CalculReponse;
import com.exemple.calcul.grpc.CalculRequest;
import io.grpc.ManagedChannel;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class CalculGrpcClient {

    private static final String SERVICE = "calcul-service";

    private final DiscoveryClient discoveryClient;
    private final GrpcChannelFactory channelFactory;

    // Un canal par adresse hote:port
    private final Map<String, ManagedChannel> canaux =
            new ConcurrentHashMap<>();

    // Compteur du tour de role
    private final AtomicInteger compteur = new AtomicInteger();

    public CalculGrpcClient(DiscoveryClient discoveryClient,
                            GrpcChannelFactory channelFactory) {
        this.discoveryClient = discoveryClient;
        this.channelFactory = channelFactory;
    }

    public CalculReponse calculer(String operateur, int a, int b) {

        // 1. Recuperer les instances dans Eureka
        List<ServiceInstance> instances =
                discoveryClient.getInstances(SERVICE);

        if (instances.isEmpty()) {
            throw new IllegalStateException(
                    "Aucune instance de " + SERVICE + " dans l'annuaire");
        }

        // 2. Tour de role : instance 0, 1, 0, 1...
        ServiceInstance instance = instances.get(
                Math.floorMod(compteur.getAndIncrement(), instances.size()));

        // 3. Recuperer le port gRPC depuis les metadonnees
        String portGrpc = instance.getMetadata()
                .getOrDefault("grpc.port", "9090");

        String adresse = instance.getHost() + ":" + portGrpc;

        // 4. Creer ou reutiliser le canal
        ManagedChannel canal = canaux.computeIfAbsent(
                adresse, channelFactory::createChannel);

        // 5. Construire la requete gRPC
        CalculRequest requete = CalculRequest.newBuilder()
                .setOperateur(operateur)
                .setA(a)
                .setB(b)
                .build();

        System.out.println(
                "[historique-service] gRPC -> " + adresse + " : " + operateur);

        // 6. Appeler calcul-service
        return CalculGrpc.newBlockingStub(canal).calculer(requete);
    }
}
