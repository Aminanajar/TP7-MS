package org.example.historiqueservice.tools;

import com.exemple.calcul.grpc.CalculReponse;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.example.historiqueservice.client.CalculGrpcClient;
import org.example.historiqueservice.model.Operation;
import org.example.historiqueservice.service.OperationService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
public class HistoriqueTools {

    private static final List<String> OPERATEURS =
            List.of("somme", "soustraction", "produit", "division");

    private final OperationService operationService;
    private final CalculGrpcClient calculGrpcClient;

    public HistoriqueTools(OperationService operationService,
                           CalculGrpcClient calculGrpcClient) {
        this.operationService = operationService;
        this.calculGrpcClient = calculGrpcClient;
    }

    @McpTool(
            name = "enregistrerOperation",
            description = "Enregistre une operation dans l'historique de la calculatrice : "
                    + "calcule le resultat puis le conserve avec un numero. "
                    + "Operateurs acceptes : somme, soustraction, produit, division."
    )
    public String enregistrerOperation(
            @McpToolParam(description = "Operateur : somme, soustraction, produit ou division", required = true)
            String operateur,
            @McpToolParam(description = "Premier operande a", required = true)
            int a,
            @McpToolParam(description = "Second operande b", required = true)
            int b) {

        System.out.println("[historique-service] MCP enregistrerOperation "
                + operateur + " " + a + " " + b);

        if (!OPERATEURS.contains(operateur)) {
            return "Echec : operateur inconnu : " + operateur;
        }

        try {
            CalculReponse reponse = calculGrpcClient.calculer(operateur, a, b);
            double resultat = reponse.getResultat();
            Operation op = operationService.ajouter(
                    new Operation(0, operateur, a, b, resultat));
            return "Operation n°" + op.getId() + " enregistree : "
                    + operateur + " de " + a + " et " + b + " = " + resultat;
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() == Status.Code.INVALID_ARGUMENT) {
                return "Echec de l'enregistrement : " + e.getStatus().getDescription();
            }
            return "Echec : calcul-service injoignable (gRPC " + e.getStatus().getCode() + ")";
        } catch (IllegalStateException e) {
            return "Echec : " + e.getMessage();
        }
    }

    @McpTool(
            name = "listerOperations",
            description = "Liste toutes les operations enregistrees dans l'historique, avec leur numero"
    )
    public String listerOperations() {
        System.out.println("[historique-service] MCP listerOperations");
        List<Operation> ops = operationService.lister();
        if (ops.isEmpty()) {
            return "L'historique est vide.";
        }
        return ops.stream()
                .map(op -> "n°" + op.getId() + " : " + op.getOperateur()
                        + " de " + op.getA() + " et " + op.getB() + " = " + op.getResultat())
                .collect(Collectors.joining("\n"));
    }

    @McpTool(
            name = "lireOperation",
            description = "Retourne une operation de l'historique a partir de son numero (id)"
    )
    public String lireOperation(
            @McpToolParam(description = "Numero (id) de l'operation", required = true)
            int id) {
        System.out.println("[historique-service] MCP lireOperation " + id);
        Operation op = operationService.lire(id);
        if (op == null) {
            return "Aucune operation ne porte le numero " + id;
        }
        return "Operation n°" + op.getId() + " : " + op.getOperateur()
                + " de " + op.getA() + " et " + bOuResultat(op);
    }

    private String bOuResultat(Operation op) {
        return op.getA() + " et " + op.getB() + " = " + op.getResultat();
    }
}