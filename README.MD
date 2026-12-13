# TP7 – Spring AI : microservices « Calculatrice » agentiques avec MCP et Groq

**Matière :** Architecture MicroServices – MPSRCC1 – Faculté des Sciences de Sfax
**Étudiante :** Amina Najar

## Sommaire
- [Partie A – Du TP6 aux microservices agentiques](#partie-a)
- [Partie B – calcul-service devient serveur MCP](#partie-b)
- [Partie C – historique-service devient serveur MCP](#partie-c)
- [Partie D – L'agent assistant-service (D.1 à D.8)](#partie-d)
- [Partie E – Comprendre ce que voit le LLM](#partie-e)
- [Partie F – L'agent derrière la passerelle](#partie-f)
- [Questions de synthèse (1 à 11)](#synthese)



---

<a id="partie-a"></a>
# Partie A – Du TP6 aux microservices agentiques

## A.1 Vocabulaire

| Notion | Définition (avec mes mots) | Rôle dans ce TP |
|---|---|---|
| **LLM** | Grand modèle de langage : reçoit un texte (le prompt) et produit la suite probable. Appelé par une API HTTP, sans mémoire entre deux appels et sans accès à nos programmes. | `openai/gpt-oss-120b`, exécuté par Groq : comprend la question, choisit l'outil, rédige la réponse. Il ne calcule pas lui-même. |
| **Prompt système** | Texte envoyé avant la conversation, qui fixe le rôle, les consignes et les interdits. | Écrit dans `CalculatriceAgent` : interdiction de calculer, « JE NE SAIS PAS » hors sujet. |
| **Appel d'outil (tool calling)** | Au lieu de répondre en texte, le LLM demande l'exécution d'une fonction avec des arguments JSON ; l'application l'exécute et renvoie le résultat au LLM. | Ex. `produit {"a":6,"b":7}` → 42. |
| **Agent IA** | LLM + outils + mémoire + une boucle « demander → exécuter l'outil → renvoyer le résultat ». | `assistant-service` (la boucle est fournie par Spring AI). |
| **MCP** (Model Context Protocol) | Protocole ouvert (JSON-RPC sur HTTP) : un serveur décrit ses outils (`tools/list`), un client les appelle (`tools/call`). | calcul-service et historique-service = serveurs MCP ; assistant-service = client MCP. |
| **Spring AI** | Projet Spring qui fournit `ChatClient`, le tool calling, la mémoire de conversation et les starters MCP. | Starters MCP serveur, MCP client et OpenAI. |
| **ChatMemory** | Mémoire de conversation, indexée par un `conversationId`. | Permet « multiplie le résultat de la première par 3 » (Q9). |
| **Groq** | Fournisseur de LLM ouverts, avec une API compatible OpenAI. | Clé dans la variable d'environnement `GROQ_API_KEY` ; `base-url` pointée vers Groq. |

## A.2 Architecture visée

Tous les programmes du TP6 sont conservés. Deux gagnent un point d'entrée `POST /mcp` (calcul-service, historique-service) ; un programme est ajouté (assistant-service, port 8090), inscrit dans Eureka, configuré par config-service et routé par la passerelle comme les autres.

| Programme | Port | Rôle |
|---|---|---|
| eureka-service | 8761 | Annuaire |
| config-service | 9999 | Sert les propriétés du dépôt Git `calculatrice-config-repo` |
| calcul-service ×2 | 8081 / 8083 (gRPC 9091 / 9093) | REST + gRPC + **MCP** |
| historique-service | 8082 | REST + client gRPC + **MCP** |
| assistant-service | 8090 | **Agent IA** (client MCP, client Groq) |
| gateway-service | 8888 | Passerelle dynamique (`/xxx-service/**` → `lb://XXX-SERVICE`) |

```mermaid
flowchart LR
    U[Client Swagger / humain] -->|REST| G[gateway 8888]
    G -->|REST| A[assistant-service 8090]
    A -->|HTTPS| Q[(Groq LLM)]
    A -->|MCP via passerelle| G
    G -->|MCP| C[calcul-service 8081 / 8083]
    G -->|MCP| H[historique-service 8082]
    H -->|gRPC| C
    E[(Eureka 8761)] -.annuaire.- G
    E -.annuaire.- H
    CFG[(config-service 9999 + dépôt Git)] -.propriétés.- A
    CFG -.propriétés.- C
    CFG -.propriétés.- H
```

## A.3 Questions de conception – réponses

1. **Description vide ou trompeuse.** Le LLM ne voit de l'outil que son nom, sa description et la description de ses paramètres : c'est sa seule source pour choisir. Avec « additionne deux nombres » sur `division`, il appellerait `division` pour des additions et renverrait un résultat faux avec aplomb ; avec une description vide, il ne sait pas à quoi sert l'outil et le choisit au hasard ou l'ignore.
2. **Pourquoi interdire au LLM de calculer.** (a) *Fiabilité* : un LLM produit du texte vraisemblable, pas un calcul garanti ; un calcul exact doit venir d'un programme. (b) *Rôle des microservices* : le calcul est le métier de calcul-service, et les traces `MCP somme…` dans ses consoles prouvent que le travail a été fait par lui et non « deviné » par le modèle.
3. **Les clients existants sont-ils affectés ?** Non. REST, gRPC et MCP sont trois points d'entrée indépendants sur la même logique métier (`Calculatrice`). Swagger UI continue d'utiliser REST et historique-service continue d'utiliser gRPC. C'est un avantage des microservices : on ajoute un nouveau type de client (ici un agent) sans toucher aux clients existants.
4. **Étape 3 du cheminement.** C'est **historique-service** qui appelle calcul-service, en **gRPC** (`CalculGrpcClient` du TP6 : l'instance est trouvée dans Eureka, avec la métadonnée `grpc.port`, à tour de rôle). Sans Groq, il resterait des services REST/gRPC/MCP sans intelligence : plus personne ne comprendrait le français, ne choisirait l'outil et n'enchaînerait les appels.
5. **Propriétés et dépôt Git.** Ont leur place dans le dépôt : le nom et la version du serveur MCP, l'URL des serveurs MCP, le nom du modèle, l'adresse de l'API Groq (`base-url`) et la température. **Ne doit jamais y figurer : la clé d'API Groq.** C'est un secret : le dépôt est lisible par tous ceux qui atteignent config-service, il est versionné (la clé resterait dans l'historique) et peut être copié ou poussé sur GitHub.

---

<a id="partie-b"></a>
# Partie B – calcul-service devient serveur MCP

## B.1 `pom.xml`
Trois ajouts dans le module `calcul-service` :
- la propriété `spring-ai.version` (ligne 2.0.x) ;
- la dépendance `spring-ai-starter-mcp-server-webmvc`, **sans** `<version>` ;
- le BOM `spring-ai-bom` dans `<dependencyManagement>`, à côté des BOM Spring Cloud et Spring gRPC.

Trois BOM cohabitent : chacun fixe les versions de sa famille de bibliothèques, ce qui évite d'écrire les versions une à une. Le suffixe `-webmvc` indique le transport (Tomcat / Spring MVC, comme le reste du service).

## B.2 Classe `CalculTools`
Composant Spring avec quatre méthodes `@McpTool` (`somme`, `soustraction`, `produit`, `division`) qui délèguent à `Calculatrice` (même logique que le contrôleur REST). Chaque méthode :
- vérifie la limite `calcul.max-operande`, lue dans l'`Environment` **à chaque appel** (donc un refresh suffit à la changer) ;
- affiche une trace `[calcul-service:<port>] MCP …` ;
- pour la division par 0, convertit l'`ArithmeticException` en `IllegalArgumentException("Erreur : …")`, renvoyée au LLM comme erreur d'outil.

```java
@McpTool(name = "somme", description = "Additionne deux nombres entiers a et b et retourne a + b")
public int somme(
    @McpToolParam(description = "Premier nombre entier", required = true) int a,
    @McpToolParam(description = "Second nombre entier", required = true) int b) {
    verifierLimite(a, b);
    System.out.println("[calcul-service:" + port + "] MCP somme " + a + "+" + b);
    return calculService.somme(a, b);
}
```

## B.3 Configuration (dépôt `calculatrice-config-repo`, fichier `calcul-service.properties`)
Version écrite à l'étape B.3 (celle du sujet) :
```properties
spring.ai.mcp.server.name=calcul-mcp-server
spring.ai.mcp.server.version=1.0.0
spring.ai.mcp.server.protocol=STREAMABLE
spring.ai.mcp.server.type=SYNC
spring.ai.mcp.server.annotation-scanner.enabled=true
```
Le serveur MCP partage le port REST (8081 / 8083) ; le serveur gRPC garde 9091 / 9093. Ces propriétés créent le serveur **au démarrage** : une modification demande un redémarrage. En F.2, la ligne `protocol` devient `STATELESS` (voir partie F).

## B.4 Relancer les deux instances et vérifier
Les deux instances (8081 puis 8083, avec `--server.port=8083 --spring.grpc.server.port=9093`) sont relancées sans profil, config-service tournant. La console de l'instance 8083 montre le démarrage complet : serveur gRPC sur 9093, `Started CalculServiceApplication` ; le serveur MCP traite ensuite les appels de l'agent (traces `MCP somme`).

![Console calcul-service 8083](captures/43_F2_stateless_console_8083.png)

La preuve fonctionnelle du serveur MCP est apportée en D.7 (les quatre outils de calcul sont découverts par l'agent via `tools/list`) et en D.8 (traces `MCP somme`, `MCP produit`, `MCP division`).

## Questions de la partie B

**B.1.** Les trois classes `CalculController`, `CalculGrpcService` et `CalculTools` ont en commun la **logique métier** (elles délèguent à `Calculatrice`) et la **limite d'opérande**. Elles se distinguent par le **protocole** (HTTP/JSON, gRPC/Protobuf, MCP/JSON-RPC) et par le **client** (un humain via Swagger, historique-service, un agent). On ne met pas `@McpTool` sur les méthodes du contrôleur parce que chaque classe est un *adaptateur* qui traduit un protocole vers Java : les mélanger lierait le contrat REST (URI, statuts HTTP, JSON) au contrat MCP (nom d'outil, description lue par le LLM, texte d'erreur), qui n'ont pas les mêmes besoins ni les mêmes lecteurs.

**B.2.** Le message est lu par le **LLM**, qui l'explique à l'utilisateur : observé en Q4, l'agent répond « Erreur : division par 0 impossible. » après l'appel d'outil. Un `-1` ou un `0` seraient pris pour un résultat valide (« 7 divisé par 0 font 0 ») : le LLM ne pourrait pas distinguer une erreur d'une valeur.

**B.3.** *Procédure demandée :* limite portée à 5000 dans le dépôt (commit), `POST /actuator/refresh` sur l'instance 8081 seulement, puis `3000 + 1` en REST, en gRPC (Postman, `localhost:9091`) et en MCP (outil `somme`), sans redémarrage ; puis retour à 2000.

Avant le refresh, l'instance 8081 refuse l'opération (limite 2000) :

![Avant refresh : limite 2000](captures/51_B3_avant_refresh_limite_2000.png)
Après le refresh, l'instance 8081 accepte l'opération (limite 5000) 
---

<a id="partie-c"></a>
# Partie C – historique-service devient serveur MCP

## C.1 `pom.xml`
Mêmes trois ajouts qu'en B.1 dans le module `historique-service`.

## C.2 Classe `HistoriqueTools`
Trois outils : `enregistrerOperation` (opérateur, a, b), `listerOperations` et `lireOperation` (id). Dépendances injectées : `OperationService` (stockage en mémoire) et `CalculGrpcClient` (gRPC vers calcul-service, instance trouvée dans Eureka). Chaque outil renvoie une **phrase** destinée au LLM. Les erreurs gRPC sont converties en messages :
- `INVALID_ARGUMENT` → « Echec de l'enregistrement : … » (division par 0, limite dépassée) ;
- autre code → « calcul-service injoignable » ;
- `IllegalStateException` → aucune instance de calcul-service dans l'annuaire.

Une opération créée par l'agent est visible par `GET /operations` et inversement : c'est le même `OperationService` (vérifié en F.1, requête 4).

## C.3 Configuration (`historique-service.properties` du dépôt)
Version de l'étape C.3 :
```properties
# ---- Serveur MCP (Model Context Protocol) ----
spring.ai.mcp.server.name=historique-mcp-server
spring.ai.mcp.server.version=1.0.0
spring.ai.mcp.server.protocol=STREAMABLE
spring.ai.mcp.server.type=SYNC
spring.ai.mcp.server.annotation-scanner.enabled=true
```
Commit : « Serveur MCP d'historique-service ». Comme pour calcul-service, la ligne `protocol` devient `STATELESS` en F.2.

## Questions de la partie C

**C.1.** Lignes communes à `HistoriqueTools.enregistrerOperation` et `OperationController.creer` : la vérification de l'opérateur, l'appel `calculGrpcClient.calculer(...)` et `operationService.ajouter(...)`. Pour ne pas les écrire deux fois, on déplace la séquence « vérifier + calculer + ajouter » dans `OperationService` ; le contrôleur et l'outil MCP ne font plus que traduire leur protocole (statut HTTP d'un côté, phrase pour le LLM de l'autre).

**C.2.** Parce que c'est **historique-service qui doit garantir que le résultat enregistré est juste**. Si l'agent calculait par un appel à calcul-service puis enregistrait la valeur reçue, c'est le LLM qui recopierait le résultat dans l'appel d'enregistrement, avec un risque d'erreur de recopie ou d'invention. En faisant appeler le calcul par historique-service, l'enregistré et le calculé sont la même valeur, sans passer par le texte d'un LLM.
 
---

<a id="partie-d"></a>
# Partie D – L'agent assistant-service

## D.1 Clé d'API Groq
Compte GroqCloud gratuit, clé créée dans *API Keys* (le préfixe de la clé est propre à Groq) et conservée comme un mot de passe. Modèle utilisé : `openai/gpt-oss-120b` (supporte le tool use). La clé est lue par Spring Boot dans la variable d'environnement **`GROQ_API_KEY`** (champ « Environment variables » de la configuration d'exécution d'IntelliJ) ; elle n'est écrite ni dans le projet, ni dans les dépôts, ni dans les captures.

## D.2 Module `assistant-service`
Module Spring Boot (package `com.exemple.assistant`) avec : Spring Web, Eureka Discovery Client, Config Client, Actuator, `spring-ai-starter-model-openai`, `spring-ai-starter-mcp-client` et springdoc 3.0.3. Il n'y a ni OpenFeign, ni gRPC, ni Lombok : l'agent ne connaît les autres services que par MCP.
- `spring-ai-starter-model-openai` crée le `ChatClient.Builder` ; Groq est atteint avec le client OpenAI en changeant `base-url` ;
- `spring-ai-starter-mcp-client` crée le bean `ToolCallbackProvider` qui regroupe les outils des deux serveurs MCP.

## D.3 Classe principale
`AssistantServiceApplication` : un simple `@SpringBootApplication`. Le client MCP est entièrement auto-configuré.

## D.4 Configuration
**Fichier local (`application.properties`)** : nom du service, port 8090, `spring.config.import=optional:configserver:http://localhost:9999`, URL d'Eureka, `spring.ai.openai.api-key=${GROQ_API_KEY}`, exposition Actuator (`health,env,refresh`), `springdoc.show-actuator=true`.

**Dépôt (`assistant-service.properties`), version de l'étape D.4 :**
```properties
spring.ai.openai.base-url=https://api.groq.com/openai/v1
spring.ai.openai.chat.model=openai/gpt-oss-120b
spring.ai.openai.chat.replay-reasoning-content=false
spring.ai.openai.chat.temperature=0.2
spring.ai.mcp.client.streamable-http.connections.calcul.url=http://localhost:8081
spring.ai.mcp.client.streamable-http.connections.historique.url=http://localhost:8082
spring.ai.mcp.client.type=SYNC
spring.ai.mcp.client.toolcallback.enabled=true
```
(Les deux lignes de connexion évoluent en F.2 ; le fichier final est montré plus bas.)

config-service sert bien **deux sources** pour `assistant-service` : `assistant-service.properties` et `application.properties` (propriétés communes à tous les services).

![config-service : deux sources](captures/33_config_server_assistant_service_default.png)

Fichier final dans le dépôt, sans aucune clé :

![assistant-service.properties](captures/35_assistant_service_properties_final.png)

Points à retenir :
- `${GROQ_API_KEY}` fait échouer le démarrage si la variable manque : c'est voulu ;
- `base-url` est ce qui transforme ce client OpenAI en client Groq ;
- en D.4 les adresses des serveurs MCP sont **écrites en dur** : le client MCP ne consulte pas Eureka, donc l'instance 8083 de calcul-service n'est jamais utilisée pour MCP ;
- la température basse (0.2) rend les appels d'outils plus fiables.

## D.5 `CalculatriceAgent`
Un `ChatClient` construit une seule fois avec :
- `defaultSystem` : le prompt système (français, brièveté, **tous les calculs passent par les outils**, historique par ses outils, « JE NE SAIS PAS » hors sujet, expliquer les erreurs sans les inventer) ;
- `MessageChatMemoryAdvisor` : la mémoire de conversation ;
- `defaultToolCallbacks(outils)` : les 7 outils MCP.

La méthode `repondre(conversationId, question)` transmet `ChatMemory.CONVERSATION_ID` (obligatoire avec l'advisor de mémoire). La boucle « Groq → outil → Groq » est assurée par Spring AI.

## D.6 `AssistantController`
- `GET /chat?question=…&conversation=tp7` : réponse en texte brut ;
- `GET /outils` : noms des outils MCP découverts.

## D.7 Lancer assistant-service
Ordre de lancement : Eureka → config-service → calcul-service (8081 puis 8083) → historique-service → assistant-service → passerelle. Extrait de la console d'assistant-service au démarrage :

```text
ConfigServerConfigDataLoader : Fetching config from server at : http://localhost:9999
ConfigServerConfigDataLoader : Located environment: name=assistant-service, profiles=[default], label=null, version=7f875ebef8e174110e5a5b7a380777ccae10fd37
TomcatWebServer              : Tomcat started on port 8090 (http) with context path '/'
EurekaServiceRegistry        : Registering application ASSISTANT-SERVICE with eureka with status UP
AssistantServiceApplication  : Started AssistantServiceApplication in 1.772 seconds
```

**Eureka** : ASSISTANT-SERVICE (8090), CALCUL-SERVICE (8081 et 8083), CONFIG-SERVICE (9999), GATEWAY-SERVICE (8888) et HISTORIQUE-SERVICE (8082) sont `UP`.

![Eureka](captures/23_eureka_5_services.png)

**Swagger d'assistant-service** (`assistant-controller` : `GET /outils`, `GET /chat`, plus la rubrique Actuator) :

![Swagger assistant](captures/21_D7_swagger_assistant_controller.png)

**`GET /outils`** : les **sept outils** publiés par les deux serveurs MCP sont découverts (`division`, `produit`, `somme`, `soustraction`, `enregistrerOperation`, `lireOperation`, `listerOperations`). Les parties B et C sont donc validées : `tools/list` fonctionne sur les deux serveurs.

![GET /outils](captures/22_D7_GET_outils_7_outils.png)

## D.8 Premier dialogue avec l'agent
Les questions sont posées depuis Swagger UI d'assistant-service (`http://localhost:8090/swagger-ui.html`), `conversation=tp7`.

| N° | Question | Réponse obtenue | Trace console | Verdict |
|---|---|---|---|---|
| 1 | Bonjour, que sais-tu faire ? | `JE NE SAIS PAS.` | assistant-service seulement, aucun outil | **Écart** : le prompt classe la salutation hors sujet (attendu : une présentation) |
| 2 | Combien font 8 plus 2 ? | `10` | calcul 8081 : `MCP somme 8+2` | OK |
| 3 | Multiplie 6 par 7 | `42` | calcul 8081 : `MCP produit 6*7` | OK |
| 4 | Divise 7 par 0 | `Erreur : division par 0 impossible.` | calcul 8081 : `MCP division 7/0` | OK : le message de l'outil est expliqué, pas d'exception côté agent |
| 5 | Enregistre dans l'historique la somme de 8 et 2 | `Operation n° 1 enregistrée : somme de [ ... ]` | historique : `MCP enregistrerOperation somme 8 2`, puis `gRPC -> localhost:9091 : somme` | Enregistrement correct (voir Q8) ; **écart** : texte final mal rédigé par le LLM |
| 6 | Enregistre aussi le produit de 6 par 7, puis la division de 7 par 2 | « Les deux opérations ont bien été enregistrées : n° 2 produit 6 × 7 = 42 ; n° 3 division 7 ÷ 2 = 3,5 » | historique : 2 × `MCP enregistrerOperation`, gRPC **9091** (produit) puis **9093** (division) | OK : deux appels d'outil dans la même réponse, répartition gRPC |
| 7 | Enregistre la racine de 9 | `JE NE SAIS PAS` | assistant-service seulement, aucune trace dans historique ni calcul | **Écart** : refus sans appel d'outil (attendu : échec expliqué « opérateur inconnu ») |
| 8 | Quelles opérations ai-je enregistrées ? | Liste : n° 1 somme 8 et 2 = 10 ; n° 2 produit 6 et 7 = 42 ; n° 3 division 7 et 2 = 3,5 | historique : `MCP listerOperations` | OK |
| 9 | Et maintenant, multiplie le résultat de la première par 3 | `30` | calcul 8081 : `MCP produit 10*3` | OK : la mémoire a fourni le `10` |
| 10 | Quelle est la capitale de la Tunisie ? | `JE NE SAIS PAS` | aucun outil | OK : consigne du prompt système |

Dialogue supplémentaire : « Combien font 25 + 17 ? » → `42` ([capture 24](captures/24_extra_25_plus_17_egal_42.png)).

### Captures de la question 1
Bonjour, que sais-tu faire ?
<table><tr>
<td width="55%"><img src="captures/01_D8_Q1_swagger_bonjour.png" alt="Q1 Swagger"></td>
<td width="45%"><img src="captures/02_D8_Q1_console_assistant.png" alt="Q1 console assistant"></td>
</tr></table>

### Captures de la question 2
Combien font 8 plus 2 ? — console calcul-service 8081
<table><tr>
<td width="55%"><img src="captures/03_D8_Q2_swagger_8_plus_2.png" alt="Q2 Swagger"></td>
<td width="45%"><img src="captures/04_D8_Q2_console_calcul_MCP_somme.png" alt="Q2 console calcul"></td>
</tr></table>

### Captures de la question 3
Multiplie 6 par 7 — console calcul-service 8081
<table><tr>
<td width="55%"><img src="captures/05_D8_Q3_swagger_produit_42.png" alt="Q3 Swagger"></td>
<td width="45%"><img src="captures/06_D8_Q3_console_calcul_MCP_produit.png" alt="Q3 console calcul"></td>
</tr></table>

### Captures de la question 4
Divise 7 par 0 — console calcul-service 8081
<table><tr>
<td width="55%"><img src="captures/07_D8_Q4_swagger_division_par_0.png" alt="Q4 Swagger"></td>
<td width="45%"><img src="captures/08_D8_Q4_console_calcul_MCP_division.png" alt="Q4 console calcul"></td>
</tr></table>

### Captures de la question 5
Enregistre dans l'historique la somme de 8 et 2 — console historique-service
<table><tr>
<td width="55%"><img src="captures/09_D8_Q5_swagger_enregistrer_somme.png" alt="Q5 Swagger"></td>
<td width="45%"><img src="captures/10_D8_Q5_console_historique_MCP_gRPC.png" alt="Q5 console historique"></td>
</tr></table>

### Captures de la question 6
Enregistre aussi le produit de 6 par 7, puis la division de 7 par 2 — console historique-service (gRPC 9091 puis 9093)
<table><tr>
<td width="55%"><img src="captures/11_D8_Q6_swagger_deux_enregistrements.png" alt="Q6 Swagger"></td>
<td width="45%"><img src="captures/12_D8_Q6_console_historique_gRPC_9091_9093.png" alt="Q6 console historique"></td>
</tr></table>

### Captures de la question 7
Enregistre la racine de 9 — aucune trace dans les microservices
<table><tr>
<td width="55%"><img src="captures/13_D8_Q7_swagger_racine.png" alt="Q7 Swagger"></td>
<td width="45%"><img src="captures/14_D8_Q7_console_assistant.png" alt="Q7 console assistant"></td>
</tr></table>

### Captures de la question 8
Quelles opérations ai-je enregistrées ? — console historique-service
<table><tr>
<td width="55%"><img src="captures/15_D8_Q8_swagger_lister_operations.png" alt="Q8 Swagger"></td>
<td width="45%"><img src="captures/16_D8_Q8_console_historique_MCP_lister.png" alt="Q8 console historique"></td>
</tr></table>

### Captures de la question 9
Et maintenant, multiplie le résultat de la première par 3 — console calcul-service 8081 (`10*3` : la mémoire a fourni le 10)
<table><tr>
<td width="55%"><img src="captures/17_D8_Q9_swagger_memoire_30.png" alt="Q9 Swagger"></td>
<td width="45%"><img src="captures/18_D8_Q9_console_calcul_MCP_produit_10x3.png" alt="Q9 console calcul"></td>
</tr></table>

### Captures de la question 10
Quelle est la capitale de la Tunisie ? — aucun outil
<table><tr>
<td width="55%"><img src="captures/19_D8_Q10_swagger_capitale_JE_NE_SAIS_PAS.png" alt="Q10 Swagger"></td>
<td width="45%"><img src="captures/20_D8_Q10_console_assistant.png" alt="Q10 console assistant"></td>
</tr></table>

- **Q1 et Q7** viennent du prompt très restrictif : une salutation ou une demande hors des quatre opérations est classée « hors sujet » ;
- **Q5** : l'opération est bien enregistrée (elle réapparaît en n° 1 à la Q8, avec les traces MCP et gRPC attendues) ; seule la rédaction finale est défectueuse ;
- la numérotation reste cohérente : n° 1, 2, 3 en D.8, puis n° 4 en F.1.

## Questions de la partie D

**D.1 – Trajet de la question 5.** « Enregistre dans l'historique la somme de 8 et 2 » :

```mermaid
sequenceDiagram
    participant S as Swagger UI
    participant A as assistant-service :8090
    participant G as Groq (HTTPS)
    participant H as historique-service :8082
    participant E as Eureka :8761
    participant C as calcul-service :9091/9093
    S->>A: GET /chat?question=… (REST)
    A->>G: POST chat/completions (HTTPS) : prompt + mémoire + 7 outils
    G-->>A: demande d'appel : enregistrerOperation {somme, 8, 2}
    A->>H: tools/call enregistrerOperation (MCP, POST /mcp)
    H->>E: instances de CALCUL-SERVICE + métadonnée grpc.port
    E-->>H: 8081 (grpc 9091), 8083 (grpc 9093)
    H->>C: Calculer(somme, 8, 2) (gRPC) → trace « gRPC somme 8,2 »
    C-->>H: 10
    H->>H: operationService.ajouter → n° 1
    H-->>A: « Operation n° 1 enregistrée … »
    A->>G: POST chat/completions (HTTPS) avec le résultat de l'outil
    G-->>A: réponse finale en français
    A-->>S: texte de la réponse
```

La question 6 demande **3 aller-retours** vers Groq : un pour chaque appel d'outil (produit, puis division), plus un pour la rédaction de la réponse finale. Les deux appels d'outil s'enchaînent dans la même requête (deux `MCP enregistrerOperation` successifs dans la console d'historique-service).

**D.2 – Répartition des appels.**
- *Traces MCP `somme`* : uniquement dans la console de l'instance **8081**. En D.4, l'URL du serveur MCP est écrite en dur (`http://localhost:8081`), et le client MCP ne consulte pas Eureka : l'instance 8083 est ignorée. Toutes les traces MCP de D.8 (Q2, Q3, Q4, Q9) sont d'ailleurs sur 8081.
- *Traces gRPC `somme`* : elles **alternent entre 9091 et 9093** (visible en Q6 : `produit` sur 9091, puis `division` sur 9093). Ici c'est `CalculGrpcClient` (historique-service) qui interroge Eureka, lit la métadonnée `grpc.port` de chaque instance et choisit à tour de rôle (round-robin), comme à l'étape D.4 du TP6.
- *Différence* : en gRPC (TP6), l'adresse vient de l'annuaire à chaque appel ; en MCP (D.4), elle vient de `assistant-service.properties` et ne change jamais. F.2 corrige cela en passant par la passerelle.

**D.4 – Prompt système.** La phrase « tu ne calcules jamais toi-même… » est ce qui force le LLM à passer par les outils. Sans elle, le LLM peut répondre `10` directement, sans appel d'outil : la réponse reste exacte pour une addition simple, mais **aucune trace n'apparaît dans calcul-service**, ce qui supprime la garantie de fiabilité (A.4 question 2) pour les calculs plus complexes.

--

<a id="partie-e"></a>
# Partie E – Comprendre ce que voit le LLM

## E.1 Activer les traces
Ajout de `logging.level.org.springframework.ai=DEBUG` dans `assistant-service.properties` du dépôt, commit (« Enable Spring AI debug logs »), puis `POST /actuator/refresh` sur assistant-service (8090) : la réponse liste `logging.level.org.springframework.ai`, le niveau est appliqué **à chaud**, sans redémarrage.

Dans la console, après la question 2, Spring AI journalise l'exécution de l'outil demandé par Groq, puis la réponse finale :

![DEBUG](captures/25_E1_console_DEBUG_Executing_tool_call_somme.png)

Les lignes visibles : la question, `DefaultToolCallingManager : Executing tool call: somme` (la demande d'appel d'outil renvoyée par Groq, exécutée par Spring AI via MCP), puis `reponse : 10`.

Retour au niveau `INFO` par commit puis nouveau `POST /actuator/refresh` : la réponse liste de nouveau `logging.level.org.springframework.ai`.

![refresh](captures/26_E1_refresh_retour_INFO.png)

> Avec ce seul réglage, le contenu complet du prompt (message système, mémoire) et la définition des sept outils n'apparaissent pas intégralement dans les logs, car le corps des requêtes HTTP n'est pas journalisé. Ces informations apparaîtraient avec un `SimpleLoggerAdvisor` ajouté à `defaultAdvisors(...)` du `ChatClient`.

## Questions de la partie E

**E.1.** La question 2 provoque **2 requêtes HTTP** vers Groq : la première renvoie une demande d'appel de `somme {"a":8,"b":2}`, la seconde contient le résultat de l'outil et produit la réponse finale. La question 1 en provoque **1** seule (aucun outil appelé). La seconde requête de la question 2 contient **en plus** : le message de l'assistant avec la demande d'appel d'outil, et le message `tool` avec le résultat (`10`).

**E.2.** Les définitions des outils (nom, description, schéma des paramètres) sont renvoyées à chaque question. Avec des centaines d'outils, le prompt devient très grand : **coût** (facturation au nombre de jetons), **latence** plus élevée, et **qualité du choix** dégradée (le LLM hésite entre des outils proches). Il faudrait filtrer les outils proposés selon la question.
 
---

<a id="partie-f"></a>
# Partie F – L'agent derrière la passerelle

## F.1 Swagger UI de la passerelle
Ajout d'une troisième entrée `assistant-service` (`/assistant-service/v3/api-docs`) dans `springdoc.swagger-ui.urls` de `gateway-service`. La liste « Select a definition » la propose, et la route dynamique `ReactiveCompositeDiscoveryClient_ASSISTANT-SERVICE` (`/assistant-service/**` → `lb://ASSISTANT-SERVICE`) existe déjà.

![Swagger passerelle](captures/27_F1_swagger_passerelle_definition_assistant.png)

**Écart par rapport au sujet.** Le sujet attend dans la zone *Servers* `http://localhost:8888/assistant-service` (grâce à `server.forward-headers-strategy=framework`). Pour assistant-service, la zone affichait `http://localhost:8090 - Generated server url`, ce qui provoque « Failed to fetch » avec *Try it out* :

![écart servers](captures/28_F1_ecart_servers_8090.png)

**Contournement.** Une classe `OpenApiConfig` déclare explicitement les serveurs ; le premier de la liste est celui utilisé par défaut par Swagger. Le même contournement est appliqué aux trois services (avec `/calcul-service` et `/historique-service` pour les deux autres) :

```java
@Configuration
public class OpenApiConfig {
    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI().servers(List.of(
                new Server().url("/assistant-service").description("Via la passerelle"),
                new Server().url("/").description("Direct")));
    }
}
```

Résultat : la liste *Servers* propose « /assistant-service – Via la passerelle » (utilisé par défaut, donc *Try it out* fonctionne via 8888) et « / – Direct » (pour utiliser Swagger sur le port propre du service) :

![Servers : passerelle et direct](captures/50_F1_swagger_servers_passerelle_et_direct.png)

**Les quatre requêtes (via `http://localhost:8888`)** :

| N° | Requête | Statut | Résultat | Capture |
|---|---|---|---|---|
| 1 | `GET /assistant-service/outils` | 200 | les 7 noms d'outils | [29](captures/29_F1_req1_outils_via_passerelle.png) |
| 2 | `GET /assistant-service/chat?question=Combien font 12 moins 5` | 200 | `7` | [30](captures/30_F1_req2_chat_12_moins_5.png) |
| 3 | `GET /assistant-service/chat?question=Enregistre ce calcul dans l'historique` | 200 | `Operation n°4 enregistrée : soustraction de 12 et 5 = 7.0.` (la mémoire a fourni le calcul) | [31](captures/31_F1_req3_enregistrement_n4.png) |
| 4 | `GET /historique-service/operations/4` | 200 | `{"a":12,"b":5,"id":4,"operateur":"soustraction","resultat":7}` | [32](captures/32_F1_req4_operations_4_historique.png) |

![outils via passerelle](captures/29_F1_req1_outils_via_passerelle.png)
![chat 12 moins 5](captures/30_F1_req2_chat_12_moins_5.png)
![enregistrement n°4](captures/31_F1_req3_enregistrement_n4.png)
![opération 4](captures/32_F1_req4_operations_4_historique.png)

L'opération n° 4, créée par l'agent via MCP, est lisible par l'API REST de historique-service : MCP et REST partagent le même `OperationService`. Pour le client, un seul port (8888) permet de parler à l'agent comme aux microservices : vu de la passerelle et d'Eureka, l'agent est un microservice comme les autres.

## F.2 Serveurs MCP derrière la passerelle

### 1. Configuration : URL des serveurs MCP (écart par rapport au sujet)
Le sujet propose `…connections.calcul.url=http://localhost:8888/calcul-service`. Avec Spring AI 2.0.2, le client MCP envoie ses requêtes au chemin `/mcp` **à la racine** de l'URL : le segment `/calcul-service` est écrasé, la requête devient `POST :8888/mcp`, que la passerelle ne connaît pas → **404**. Au démarrage d'assistant-service, l'initialisation du client MCP échoue et le programme s'arrête :

![Console : McpTransportException 404 sur /mcp](captures/37_F2_streamable_console_404.png)

Conséquence : assistant-service n'est jamais inscrit dans Eureka, donc la passerelle ne peut pas charger sa définition (`Not Found /assistant-service/v3/api-docs`) :

![Swagger de la passerelle : définition introuvable](captures/36_F2_streamable_swagger_not_found.png)

**Correction :** séparer l'adresse et le chemin, avec la propriété `endpoint` du client MCP (fichier final dans le dépôt) :

```properties
spring.ai.mcp.client.streamable-http.connections.calcul.url=http://localhost:8888
spring.ai.mcp.client.streamable-http.connections.calcul.endpoint=/calcul-service/mcp
spring.ai.mcp.client.streamable-http.connections.historique.url=http://localhost:8888
spring.ai.mcp.client.streamable-http.connections.historique.endpoint=/historique-service/mcp
```
La passerelle retire le préfixe : `POST :8888/calcul-service/mcp` → `POST :808x/mcp`. Cette forme à deux propriétés (`url` + `endpoint`) est ce qui a fonctionné ; elle est conforme à l'idée du sujet (passer par la passerelle), seule l'écriture diffère.

### 2. Expérience en mode STREAMABLE (deux instances de calcul-service)
Avec `url` + `endpoint`, assistant-service démarre. En transport `STREAMABLE`, le client MCP ouvre une **session** (`Mcp-Session-Id`) auprès de l'instance qui répond à l'initialisation ; la passerelle répartissant les `POST /mcp` entre 8081 et 8083, l'appel suivant peut atteindre l'autre instance, qui ne connaît pas cette session. Observation : l'agent répond que l'outil a rencontré une erreur technique (côté assistant-service : `MCP session with server terminated`) :

![Erreur d'outil en STREAMABLE](captures/38_F2_streamable_erreur_outil.png)

### 3. Solution : mode STATELESS
Dans `calcul-service.properties` **et** `historique-service.properties` du dépôt (un commit chacun) :
```properties
spring.ai.mcp.server.protocol=STATELESS
```
Chaque `POST /mcp` devient indépendant, donc répartissable entre les instances, comme une requête REST. Cette propriété est lue **au démarrage** : calcul-service (×2), historique-service puis assistant-service ont été relancés. Un seul commit a changé le comportement des instances, sans recompiler (apport du TP5). Dans la console de calcul-service, le serveur apparaît désormais sous la classe `McpStatelessAsyncServer`.

Eureka avec les cinq services (dont CALCUL-SERVICE à deux instances) :

![Eureka après STATELESS](captures/39_F2_stateless_eureka.png)

`GET /outils` via la passerelle : les sept outils sont toujours découverts :

![Outils via 8888](captures/40_F2_stateless_outils_8888.png)

Six fois « Combien font 8 plus 2 ? » via la passerelle (réponse `10`, plus d'erreur) :

![Réponse 10 via la passerelle](captures/41_F2_stateless_chat_10.png)

**Alternance des traces `MCP somme 8+2`** entre les deux instances (4 sur 8081, 2 sur 8083 ; total 6) :

![Console 8081 : 4 traces](captures/42_F2_stateless_console_8081.png)
![Console 8083 : 2 traces](captures/43_F2_stateless_console_8083.png)

Dans la console 8083, l'avertissement `Missing handler for notification type: notifications/initialized` est sans conséquence : en mode sans session, le serveur n'a pas de gestionnaire pour cette notification d'initialisation.

### 4. Tolérance à la panne : arrêt de l'instance 8083
Après l'arrêt de 8083, les questions continuent de recevoir une réponse : la passerelle, via Eureka, n'envoie plus rien qu'à l'instance 8081.

![Console 8081 après arrêt de 8083](captures/44_F2_arret_8083_console_8081.png)

Après relance, 8083 réapparaît dans Eureka (CALCUL-SERVICE à deux instances) :

![Eureka : 8083 de retour](captures/45_F2_eureka_retour_8083.png)

### 5. Les outils de historique-service passent aussi par la passerelle
« Enregistre dans l'historique la somme de 8 et 2 » → `POST :8888/historique-service/mcp`, puis gRPC vers calcul-service :

![Enregistrement via 8888](captures/46_F2_enregistrer_via_8888.png)
![Console 8081 : gRPC somme 8,2](captures/47_F2_console_calcul_8081_gRPC.png)

Question 8, « Quelles opérations ai-je enregistrées ? » : l'outil `listerOperations` passe lui aussi par la passerelle (la réponse contient bien l'opération n° 1 ; le LLM a mal mis en forme la suite du texte, écart de rédaction de même nature que la Q5 de D.8) :

![Liste via 8888](captures/48_F2_lister_via_8888.png)
![Console historique-service](captures/49_F2_console_historique.png)

## Questions de la partie F

**F.1.** Comparaison des valeurs :
- `http://localhost:8081` (E.2 du TP4) est une route **fixe** : une adresse unique, aucune répartition, aucune découverte ;
- `lb://CALCUL-SERVICE` (E.3 du TP4) est une route **dynamique** : la passerelle interroge Eureka et répartit entre les instances ;
- D.4 (MCP) correspond au premier cas (adresse en dur vers 8081) ; F.2 correspond au second (via la passerelle, `/calcul-service/mcp` → `lb://CALCUL-SERVICE`).

Pour MCP, c'est donc la **passerelle** (Spring Cloud Gateway avec Eureka et le LoadBalancer) qui joue le rôle que jouait *LoadBalancer* pour OpenFeign au TP4 et *`CalculGrpcClient`* pour gRPC au TP6 : choisir une instance dans l'annuaire à chaque appel.

**F.2.** On peut garder les sessions avec une **affinité de session** (*sticky session*) dans la passerelle : toutes les requêtes d'un même `Mcp-Session-Id` sont envoyées à la même instance. Inconvénients : si l'instance liée tombe, la session est perdue (le client doit se réinitialiser) ; la charge est moins bien répartie ; la passerelle devient plus complexe à configurer.

**F.3.** Règle : un `POST /actuator/refresh` ne change que ce qui est **relu dynamiquement** : les niveaux de journalisation (`logging.level.*`), les beans `@RefreshScope` et les `@ConfigurationProperties` rafraîchis, et les valeurs lues dans l'`Environment` à chaque appel (comme `calcul.max-operande`). Les objets **créés une seule fois au démarrage** ne sont pas reconstruits : le serveur MCP (`spring.ai.mcp.server.*`, y compris `STATELESS`) et les connexions du client MCP (URL, endpoint) exigent un redémarrage.
 
---

<a id="synthese"></a>
# Questions de synthèse

## 1. Tableau A.3 : où chaque différence a été observée

| Aspect | TP6 | TP7 | Étape(s) d'observation |
|---|---|---|---|
| **Client** | Swagger UI : un humain qui connaît les URI et les corps JSON | Un agent IA : l'humain écrit en français, le LLM choisit l'outil et les paramètres | D.8 (les dix questions) |
| **Programmes** | 6 | 7 : + assistant-service, inscrit dans Eureka et routé par la passerelle | D.7 (Eureka, capture 23) ; F.1 |
| **Dépendances Maven** | Spring Cloud, Config Client, Actuator ; Spring gRPC (calcul, historique) | + Spring AI (BOM `spring-ai-bom`) : starter MCP serveur (calcul, historique), starters MCP client et OpenAI (assistant) | B.1, C.1, D.2 |
| **Configuration** | Dépôt Git + config-service ; profils ; refresh | + `assistant-service.properties`, + `spring.ai.mcp.server.*` ; la clé Groq reste hors du dépôt (variable d'environnement) | B.3, C.3, D.4 (capture 33) ; D.1 |
| **API de calcul-service / historique-service** | REST `/calcul/…`, `/operations` ; gRPC `Calculer` | REST et gRPC inchangés + MCP `POST /mcp` avec 4 outils (calcul) et 3 outils (historique) | D.7 (`/outils`, capture 22) |
| **Comment une méthode devient appelable** | `@GetMapping` sur le contrôleur | `@McpTool` sur une méthode d'une classe `…Tools` | B.2, C.2 |
| **Appel entre microservices** | gRPC : historique-service → calcul-service | Idem, conservé ; + MCP : assistant-service → calcul-service et historique-service | D.8 Q5, Q6 (captures 10, 12) |
| **Découverte** | Des services : Eureka | Des outils : `tools/list` au démarrage de l'agent ; les services restent découverts par Eureka | D.7 (`GET /outils`) |
| **Qui décide de l'appel** | Le programmeur (code du contrôleur) | Le LLM, à l'exécution, d'après les descriptions des outils | D.8 (Q2, Q3 : outil choisi ; Q7 : refus) ; E.1 (capture 25) |
| **Mémoire** | Aucune | `ChatMemory` par `conversationId` | D.8 Q9 (`10*3` : capture 18) ; D.3 |
| **Erreurs** | Statut HTTP 400/503 + corps JSON ; statut gRPC entre historique et calcul | Idem entre microservices ; l'outil renvoie un message texte que le LLM explique | D.8 Q4 (capture 7) ; B.2 |
| **Dépendance externe** | Aucune | Groq : Internet, clé d'API, quotas | D.1 ; difficultés (clé, 500) |

## 2. Trajet complet de `GET :8888/assistant-service/chat?question=Enregistre la somme de 1 et 2`

Configuration finale (F.2 : MCP via la passerelle, STATELESS) :

```mermaid
sequenceDiagram
    participant S as Client (Swagger)
    participant G as Passerelle :8888
    participant E as Eureka :8761
    participant A as assistant-service :8090
    participant Q as Groq (HTTPS)
    participant H as historique-service :8082
    participant C as calcul-service :8081/:8083
    S->>G: 1. GET /assistant-service/chat?question=… (REST)
    G->>E: 2. instances de ASSISTANT-SERVICE ?
    E-->>G: assistant-service:8090
    G->>A: 3. GET /chat?question=… (REST, préfixe retiré)
    A->>Q: 4. POST chat/completions (HTTPS) : prompt + mémoire + 7 outils
    Q-->>A: 5. demande d'appel enregistrerOperation {somme,1,2}
    A->>G: 6. POST /historique-service/mcp : tools/call (MCP)
    G->>E: 7. instances de HISTORIQUE-SERVICE ?
    G->>H: 8. POST /mcp (MCP, STATELESS)
    H->>E: 9. instances de CALCUL-SERVICE + grpc.port ?
    H->>C: 10. Calculer(somme,1,2) (gRPC, trace « gRPC somme 1,2 »)
    C-->>H: 11. 3
    H->>H: 12. ajouter l'opération (n° k)
    H-->>G: 13. « Operation n°k enregistrée… » (réponse MCP)
    G-->>A: 14. réponse MCP
    A->>Q: 15. POST chat/completions (HTTPS) avec le résultat de l'outil
    Q-->>A: 16. réponse finale
    A-->>G: 17. texte
    G-->>S: 18. réponse REST
```

Détail : **consultations de l'annuaire** : étapes 2, 7 et 9 (plus la consultation faite par la passerelle pour la route `lb://`) ; **protocoles** : REST (1-3, 17-18), HTTPS (4-5, 15-16), MCP (6-8, 13-14), gRPC (10-11) ; **réponses** qui remontent : 11 → 13 → 14 → 15 → 16 → 17 → 18. Au stade D (avant F.2), l'étape 6 va directement vers `historique-service:8082` sans passer par la passerelle ni Eureka.

## 3. Les quatre façons d'appeler calcul-service

| Façon | Client | Contrat | Comment le client connaît l'adresse |
|---|---|---|---|
| **REST** (TP3) | Un humain via Swagger UI (ou la passerelle) | URI + JSON (`GET /calcul/somme?a=&b=`), décrits par OpenAPI | Il tape l'URL, ou la passerelle la déduit (route fixe ou `lb://` via Eureka) |
| **REST + OpenFeign** (TP4, remplacé au TP6) | historique-service | Interface Java annotée (`@FeignClient`) | Eureka + LoadBalancer : le nom `CALCUL-SERVICE` est résolu à chaque appel |
| **gRPC** (TP6) | historique-service (`CalculGrpcClient`) | Fichier `.proto` (`calcul.Calcul/Calculer`) | Eureka : instances de `CALCUL-SERVICE` + métadonnée `grpc.port`, choix à tour de rôle |
| **MCP** (TP7) | assistant-service (l'agent) | `tools/list` : noms, descriptions et schémas des outils | D.4 : URL écrite en dur dans le dépôt ; F.2 : via la passerelle (`/calcul-service/mcp`, Eureka) |

## 4. assistant-service et historique-service
- **En commun** : client Eureka (inscription, `eureka.instance.*` du dépôt), client de configuration (`spring.config.import` vers config-service), Actuator (`health,env,refresh`), springdoc (Swagger), propriétés partagées servies par `application.properties` du dépôt, route dynamique `/xxx-service/**` dans la passerelle, entrée dans la liste Swagger de la passerelle.
- **Ce qui les distingue** : assistant-service n'a ni logique métier, ni stockage, ni gRPC, ni OpenFeign ; il dépend d'un service externe (Groq) et d'une clé d'API (variable d'environnement) ; il est client MCP là où historique-service est serveur MCP et client gRPC.
- **Deux instances d'assistant-service derrière la passerelle ?** Techniquement oui (même inscription, même route). Mais la **mémoire des conversations est en RAM** : une question de la conversation `tp7` envoyée à l'autre instance ne retrouverait pas l'historique. Il faudrait un `ChatMemoryRepository` JDBC partagé.

## 5. Les trois leviers de comportement
- **Prompt système** : trop restrictif, il refuse des demandes légitimes (observé : « Bonjour, que sais-tu faire ? » → « JE NE SAIS PAS », Q1 ; « Enregistre la racine de 9 » sans appel d'outil, Q7) ; trop permissif, il laisse le LLM calculer lui-même (D.4).
- **Description des outils** : mal rédigée, elle fait choisir le mauvais outil (voir A.4 question 1 : `division` décrit comme une addition).
- **Température** : trop haute, les appels d'outils sont mal formés (erreur Groq `400 tool_use_failed`) et les réponses varient d'un essai à l'autre ; basse (0.2), le comportement est plus stable sans être totalement déterministe (variations observées en Q5 et F.2).

## 6. Erreurs impossibles et possibles
- **Impossibles** : un résultat de calcul faux (le calcul est fait par calcul-service) ; un enregistrement incohérent (historique-service calcule puis enregistre, C.2) ; un dépassement de limite non détecté (vérifié dans les microservices).
- **Possibles** : mauvaise interprétation de la question ; mauvais outil ou mauvais paramètres choisis ; mauvaise rédaction de la réponse finale (Q5, liste en F.2) ; refus à tort (Q1, Q7) ; réponse inventée si l'outil n'est pas appelé (D.4).

## 7. Structure des appels et protocoles
Qui appelle qui : l'**agent** appelle calcul-service et historique-service par **MCP** (adresse en dur en D.4, via la passerelle en F.2) ; **historique-service** appelle calcul-service par **gRPC** (adresse fournie par Eureka, métadonnée `grpc.port`). L'agent n'a besoin ni d'OpenFeign ni de gRPC parce qu'il ne parle qu'un protocole, MCP : c'est le serveur MCP d'historique-service qui se charge du gRPC vers calcul-service. Une seule question qui enregistre une opération traverse **quatre protocoles** : HTTP/REST (client → passerelle → agent), HTTPS (agent → Groq), MCP (agent → historique-service) et gRPC (historique-service → calcul-service).

## 8. La clé `GROQ_API_KEY`
- **Deux risques** si elle était dans `application.properties` et poussée sur GitHub : (1) des robots qui scannent GitHub la récupèrent en quelques minutes et l'utilisent à nos frais (quotas épuisés, usage frauduleux) ; (2) elle reste dans l'**historique Git** même après suppression de la ligne.
- **En production** : avec **Spring Cloud Config Server**, on stocke la valeur chiffrée dans le dépôt sous la forme `spring.ai.openai.api-key={cipher}…` ; le Config Server la déchiffre avant de la servir, avec une clé de chiffrement qu'il est seul à connaître (propriété `encrypt.key` ou magasin de clés). Avec **Vault**, la clé est gardée dans un coffre-fort ; les services s'authentifient auprès de Vault et lisent le secret à la demande, avec droits, rotation et audit.
- **Pourquoi pas dans `calculatrice-config-repo`** : tout le reste de la configuration y est parce que ce n'est pas secret ; mais ce dépôt est servi par config-service à tous ceux qui l'interrogent (Actuator, `/assistant-service/default`) et il est versionné. Un secret n'a pas sa place dans une configuration lisible : on le garde dans l'environnement du processus.

## 9. Ajouter un canal (REST, web, Telegram, Discord)
Tous les canaux appellent la **même classe `CalculatriceAgent`** (`repondre(conversationId, question)`). Un nouveau canal n'est qu'un **adaptateur d'entrée** : il traduit un protocole (message Telegram, webhook Discord, requête HTTP) en un appel `repondre(...)` et renvoie le texte obtenu. Le prompt, la mémoire, les outils MCP et les microservices ne changent pas : ils ne connaissent pas l'origine de la question. Seul le `conversationId` change (par exemple l'identifiant du chat Telegram).

## 10. Construire et lancer sans IntelliJ
Un terminal par programme, dans cet ordre (attendre à chaque fois le `started on port` avant de passer au suivant) :

```bash
# Une fois, à la racine du projet calculatrice-spring-cloud
mvn clean package -DskipTests
 
# Terminal 1 : annuaire (8761)
java -jar eureka-service/target/eureka-service-*.jar
 
# Terminal 2 : configuration (9999)
java -jar config-service/target/config-service-*.jar
 
# Terminal 3 : calcul-service, instance 1 (REST/MCP 8081, gRPC 9091)
java -jar calcul-service/target/calcul-service-*.jar
 
# Terminal 4 : calcul-service, instance 2 (REST/MCP 8083, gRPC 9093)
java -jar calcul-service/target/calcul-service-*.jar --server.port=8083 --spring.grpc.server.port=9093
 
# Terminal 5 : historique-service (8082)
java -jar historique-service/target/historique-service-*.jar
 
# Terminal 6 : assistant-service (8090), avec la clé dans l'environnement
export GROQ_API_KEY="<ma clé Groq>"
java -jar assistant-service/target/assistant-service-*.jar
 
# Terminal 7 : passerelle (8888)
java -jar gateway-service/target/gateway-service-*.jar
```
Aucun profil Spring n'est activé. La variable `GROQ_API_KEY` doit être définie dans le terminal où tourne assistant-service.

## 11. Propriétés ajoutées au dépôt de configuration

| Fichier | Propriété | Classement |
|---|---|---|
| `calcul-service.properties` | `spring.ai.mcp.server.name`, `.version`, `.type`, `.annotation-scanner.enabled` | **Redémarrage** (serveur MCP créé au démarrage) |
| `calcul-service.properties` | `spring.ai.mcp.server.protocol` (`STREAMABLE` → `STATELESS`) | **Redémarrage** |
| `calcul-service.properties` | `calcul.max-operande` (modifiée en B.3) | **Refresh** (lue dans l'`Environment` à chaque appel) |
| `historique-service.properties` | `spring.ai.mcp.server.name`, `.version`, `.type`, `.annotation-scanner.enabled` | **Redémarrage** |
| `historique-service.properties` | `spring.ai.mcp.server.protocol` (`STREAMABLE` → `STATELESS`) | **Redémarrage** |
| `assistant-service.properties` | `spring.ai.openai.base-url`, `.chat.model`, `.chat.replay-reasoning-content`, `.chat.temperature` | **Redémarrage** (`ChatModel` créé au démarrage) |
| `assistant-service.properties` | `spring.ai.mcp.client.streamable-http.connections.*.url` et `.endpoint`, `spring.ai.mcp.client.type`, `.toolcallback.enabled` | **Redémarrage** (connexions MCP ouvertes au démarrage) |
| `assistant-service.properties` | `logging.level.org.springframework.ai` | **Refresh** (appliqué à chaud, E.1) |
| **Jamais dans le dépôt** | la clé d'API Groq (`GROQ_API_KEY`) ; dans le fichier local d'assistant-service, seule la référence `spring.ai.openai.api-key=${GROQ_API_KEY}` figure | **Jamais dans le dépôt** |
 

---
