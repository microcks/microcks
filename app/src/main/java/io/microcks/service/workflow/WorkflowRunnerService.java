/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.microcks.service.workflow;

import io.microcks.domain.workflow.WorkflowModel.WorkflowStepOperation;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.service.workflow.view.WorkflowExampleLaunch;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.service.workflow.view.WorkflowStatus;
import io.microcks.domain.Secret;
import io.microcks.domain.SecretRef;
import io.microcks.domain.workflow.WorkflowModel.WorkflowExampleCheck;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunOrigin;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunTarget;
import io.microcks.domain.workflow.WorkflowModel.WorkflowSourceTarget;
import io.microcks.repository.SecretRepository;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.service.workflow.WorkflowDocumentService.ResolvedSource;
import io.microcks.artifact.arazzo.ArazzoWorkflow;
import io.microcks.service.arazzo.ArazzoSessionInputs;
import io.microcks.test.workflow.WorkflowRunException;
import io.microcks.test.workflow.WorkflowRunRequest;
import io.microcks.test.workflow.WorkflowRunner;
import io.microcks.test.workflow.WorkflowRunnerContext;
import io.microcks.test.workflow.WorkflowRunnerFactory;

import io.microcks.util.ObjectMapperFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Service bean launching the runs of workflows: it checks a run can be played, resolves where each source is called,
 * records the run and hands it to the runner of the format of its document. What the runner reports back is recorded by
 * {@link WorkflowRunService}.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowRunnerService {

   private static final Logger log = LoggerFactory.getLogger(WorkflowRunnerService.class);

   /** How long a step waits for its response when the run does not tell. */
   static final long DEFAULT_TIMEOUT = 10000L;

   /** An absolute http or https URL: a scheme, then a host. */
   private static final Pattern ABSOLUTE_HTTP_URL = Pattern.compile("(?i)https?://[^/?#\\s]+\\S*");

   private final WorkflowDocumentService workflowDocumentService;
   private final WorkflowResultRepository workflowResultRepository;
   private final SecretRepository secretRepository;

   /** The URL the relative references of the stored contracts resolve against, as for OpenAPI contract tests. */
   @ConfigProperty(name = "validation.resourceUrl", defaultValue = "http://localhost:8080/api/resources/")
   String validationResourceUrl;

   @ConfigProperty(name = "workflow-minion.url", defaultValue = "http://localhost:8082")
   String workflowMinionUrl;

   /**
    * Build a new WorkflowRunnerService with its required dependencies.
    * @param workflowDocumentService  The service finding the Workflow documents and linking their source descriptions
    *                                 to Microcks APIs
    * @param workflowResultRepository The repository of the runs
    * @param secretRepository         The repository of the secrets whose authorization the calls of a run carry
    */
   @Inject
   public WorkflowRunnerService(WorkflowDocumentService workflowDocumentService,
         WorkflowResultRepository workflowResultRepository, SecretRepository secretRepository) {
      this.workflowDocumentService = workflowDocumentService;
      this.workflowResultRepository = workflowResultRepository;
      this.secretRepository = secretRepository;
   }

   /**
    * Run a workflow against the Microcks mocks of the APIs its source descriptions are linked to.
    * @param documentId The id of the Arazzo document, or its title and version as {@code <title>:<version>}
    * @param workflowId The id of the workflow in that document
    * @param inputs     The inputs of the workflow, by name; null for none
    * @param timeout    How long a step waits for its response, in milliseconds; null for 10 seconds
    * @return The run, in progress; empty if the document does not exist
    * @throws WorkflowRunRefusedException if the workflow is unknown or cannot run, or if an input it needs is missing
    */
   public Optional<WorkflowResult> launchRun(String documentId, String workflowId, Map<String, Object> inputs,
         Long timeout) throws WorkflowRunRefusedException {
      return launchRun(documentId, workflowId, inputs, timeout, null, false);
   }

   /**
    * Run a workflow against the implementations of the APIs its source descriptions are linked to, against their
    * Microcks mocks, or against the mocks of some of them and the implementations of the others (mixed run).
    * @param documentId      The id of the Arazzo document, or its title and version as {@code <title>:<version>}
    * @param workflowId      The id of the workflow in that document
    * @param inputs          The inputs of the workflow, by name
    * @param timeout         How long a step waits for its response, in milliseconds; null for 10 seconds
    * @param implementations The base URL of each source sent to its implementation, the secret of the calls to the
    *                        implementations, and where each source goes in a mixed run; null for the mocks
    * @return The run, in progress; empty if the document does not exist
    * @throws WorkflowRunRefusedException if the workflow is unknown or cannot run, or cannot reach the implementations
    */
   public Optional<WorkflowResult> launchRun(String documentId, String workflowId, Map<String, Object> inputs,
         Long timeout, WorkflowRunImplementations implementations) throws WorkflowRunRefusedException {
      return launchRun(documentId, workflowId, inputs, timeout, implementations, false);
   }

   /**
    * Run a workflow against the Microcks mocks of the APIs its source descriptions are linked to.
    * @param documentId     The id of the Arazzo document, or its title and version as {@code <title>:<version>}
    * @param workflowId     The id of the workflow in that document
    * @param inputs         The inputs of the workflow, by name
    * @param timeout        How long a step waits for its response, in milliseconds; null for 10 seconds
    * @param validateSchema Whether each response is validated against the OpenAPI schema of its operation
    * @return The run, in progress; empty if the document does not exist
    * @throws WorkflowRunRefusedException if the workflow is unknown or cannot run
    */
   public Optional<WorkflowResult> launchRun(String documentId, String workflowId, Map<String, Object> inputs,
         Long timeout, boolean validateSchema) throws WorkflowRunRefusedException {
      return launchRun(documentId, workflowId, inputs, timeout, null, validateSchema);
   }

   /**
    * Run a workflow against the implementations of the APIs its source descriptions are linked to, or against their
    * Microcks mocks.
    * @param documentId      The id of the Arazzo document, or its title and version as {@code <title>:<version>}
    * @param workflowId      The id of the workflow in that document
    * @param inputs          The inputs of the workflow, by name; null for none
    * @param timeout         How long a step waits for its response, in milliseconds; null for 10 seconds
    * @param implementations The base URL of each linked source and the secret of the calls; null for the mocks
    * @param validateSchema  Whether each response is validated against the OpenAPI schema of its operation
    * @return The run, in progress; empty if the document does not exist
    * @throws WorkflowRunRefusedException if the workflow is unknown or cannot run, if an input it needs is missing, or
    *                                     if it cannot reach the implementations
    */
   public Optional<WorkflowResult> launchRun(String documentId, String workflowId, Map<String, Object> inputs,
         Long timeout, WorkflowRunImplementations implementations, boolean validateSchema)
         throws WorkflowRunRefusedException {
      Optional<WorkflowDocument> found = documentWith(documentId, workflowId);
      if (found.isEmpty()) {
         return Optional.empty();
      }
      return Optional.of(launch(found.get(), workflowId, inputs, timeout, implementations, validateSchema, null));
   }

   /**
    * Run a workflow against the Microcks mocks for an application that posted its inputs to the Mock URL of the
    * workflow; the run keeps the Mock URL as its origin.
    * @param documentId The id of the Arazzo document
    * @param workflowId The id of the workflow in that document
    * @param inputs     The inputs of the workflow, by name
    * @return The run, in progress; empty if the document does not exist
    * @throws WorkflowRunRefusedException if the workflow is unknown or cannot run, or if an input it needs is missing
    */
   public Optional<WorkflowResult> launchMockUrlRun(String documentId, String workflowId, Map<String, Object> inputs)
         throws WorkflowRunRefusedException {
      Optional<WorkflowDocument> found = documentWith(documentId, workflowId);
      if (found.isEmpty()) {
         return Optional.empty();
      }
      return Optional.of(launch(found.get(), workflowId, inputs, null, null, false, null, WorkflowRunOrigin.MOCK_URL));
   }

   /**
    * Play a recorded example of a workflow: run the workflow with the inputs of the example, then judge whether the run
    * matches what the example expects.
    * @param documentId      The id of the Arazzo document, or its title and version as {@code <title>:<version>}
    * @param workflowId      The id of the workflow in that document
    * @param exampleName     The name of the recorded example of that workflow
    * @param timeout         How long a step waits for its response, in milliseconds; null for 10 seconds
    * @param implementations The base URL of each linked source and the secret of the calls; null for the mocks
    * @param validateSchema  Whether each response is validated against the OpenAPI schema of its operation
    * @return The run, in progress; empty if the document does not exist
    * @throws WorkflowRunRefusedException if the workflow is unknown, has no such example, cannot run, if an input it
    *                                     needs is missing from the example, or if it cannot reach the implementations
    */
   public Optional<WorkflowResult> launchExampleRun(String documentId, String workflowId, String exampleName,
         Long timeout, WorkflowRunImplementations implementations, boolean validateSchema)
         throws WorkflowRunRefusedException {
      Optional<WorkflowDocument> found = documentWith(documentId, workflowId);
      if (found.isEmpty()) {
         return Optional.empty();
      }
      WorkflowExample example = workflowDocumentService.getExamples(found.get(), workflowId).stream()
            .filter(candidate -> candidate.getName().equals(exampleName)).findFirst().orElseThrow(
                  () -> new WorkflowRunRefusedException("Workflow " + workflowId + " has no example " + exampleName));
      return Optional.of(launch(found.get(), workflowId, example.getInputs(), timeout, implementations, validateSchema,
            WorkflowExampleJudge.expecting(example)));
   }

   /**
    * Play every recorded example of a workflow, one run per example: an example that cannot run is refused with its
    * reason while the others run.
    * @param documentId      The id of the Arazzo document, or its title and version as {@code <title>:<version>}
    * @param workflowId      The id of the workflow in that document
    * @param timeout         How long a step waits for its response, in milliseconds; null for 10 seconds
    * @param implementations The base URL of each linked source and the secret of the calls; null for the mocks
    * @param validateSchema  Whether each response is validated against the OpenAPI schema of its operation
    * @return How the run of each example was launched, in the order of the examples; empty if the document does not
    *         exist
    * @throws WorkflowRunRefusedException if the workflow is unknown
    */
   public Optional<List<WorkflowExampleLaunch>> launchExampleRuns(String documentId, String workflowId, Long timeout,
         WorkflowRunImplementations implementations, boolean validateSchema) throws WorkflowRunRefusedException {
      Optional<WorkflowDocument> found = documentWith(documentId, workflowId);
      if (found.isEmpty()) {
         return Optional.empty();
      }
      List<WorkflowExampleLaunch> launches = new ArrayList<>();
      for (WorkflowExample example : workflowDocumentService.getExamples(found.get(), workflowId)) {
         try {
            WorkflowResult run = launch(found.get(), workflowId, example.getInputs(), timeout, implementations,
                  validateSchema, WorkflowExampleJudge.expecting(example));
            launches.add(new WorkflowExampleLaunch(example.getName(), run.getId(), run.getNumber(), null));
         } catch (WorkflowRunRefusedException arre) {
            launches.add(new WorkflowExampleLaunch(example.getName(), null, null, arre.getMessage()));
         }
      }
      return Optional.of(launches);
   }

   /** The Arazzo document, empty if it does not exist; refused when it has no such workflow. */
   private Optional<WorkflowDocument> documentWith(String documentId, String workflowId)
         throws WorkflowRunRefusedException {
      Optional<WorkflowDocument> found = workflowDocumentService.getDocument(documentId);
      if (found.isPresent() && !found.get().workflowIds().contains(workflowId)) {
         throw new WorkflowRunRefusedException("Unknown workflow: " + workflowId);
      }
      return found;
   }

   private WorkflowResult launch(WorkflowDocument document, String workflowId, Map<String, Object> inputs, Long timeout,
         WorkflowRunImplementations implementations, boolean validateSchema, WorkflowExampleCheck example)
         throws WorkflowRunRefusedException {
      return launch(document, workflowId, inputs, timeout, implementations, validateSchema, example, null);
   }

   private WorkflowResult launch(WorkflowDocument document, String workflowId, Map<String, Object> inputs, Long timeout,
         WorkflowRunImplementations implementations, boolean validateSchema, WorkflowExampleCheck example,
         WorkflowRunOrigin origin) throws WorkflowRunRefusedException {
      String workflowContent = workflowDocumentService.contentOf(document);
      WorkflowRunner runner = runnerOf(document);
      checkRunnable(runner, workflowContent, workflowId);
      Map<String, ResolvedSource> sources = workflowDocumentService.resolveSources(document);
      WorkflowStatus status = WorkflowDocumentService.status(workflowId, document.calls(workflowId), sources);
      if (!status.runnable()) {
         throw new WorkflowRunRefusedException(
               "Workflow " + workflowId + " cannot run: " + String.join(", ", status.reasons()));
      }
      Map<String, Object> givenInputs = inputs == null ? Map.of() : inputs;
      // The inputs of a run follow the rule of a session: unknown, then of the wrong type, then missing.
      Optional<String> inputsRefusal = workflowOf(document, workflowId)
            .flatMap(workflow -> ArazzoSessionInputs.refusal(workflow, givenInputs));
      if (inputsRefusal.isPresent()) {
         throw new WorkflowRunRefusedException(inputsRefusal.get());
      }
      List<ResolvedSource> linked = sources.values().stream().filter(source -> source.api() != null).toList();
      Map<String, String> baseUrls = baseUrlsOf(document, workflowId, linked, implementations);
      // The sources the run reaches: a source the workflow does not call, given no base URL, is left out.
      List<ResolvedSource> reached = linked.stream().filter(source -> baseUrls.containsKey(source.link().sourceName()))
            .toList();
      // The secret is for the implementations: a run sending no source to its implementation neither needs nor
      // keeps it.
      boolean callsAnImplementation = reached.stream()
            .anyMatch(source -> !onMocks(source.link().sourceName(), implementations));
      Secret secret = callsAnImplementation ? secretOf(implementations) : null;
      WorkflowResult run = new WorkflowResult();
      run.setDocumentId(document.getId());
      run.setDocumentTitle(document.getTitle());
      run.setDocumentVersion(document.getVersion());
      run.setWorkflowId(workflowId);
      run.setTarget(targetOf(implementations));
      run.setSources(reached.stream()
            .map(source -> new WorkflowSourceTarget(source.link().sourceName(), source.serviceId(),
                  source.link().apiName(), source.link().apiVersion(), baseUrls.get(source.link().sourceName())))
            .toList());
      run.setSecretRef(secret == null ? null : new SecretRef(secret.getId(), secret.getName()));
      run.setInputs(givenInputs);
      run.setTimeout(timeout == null ? DEFAULT_TIMEOUT : timeout);
      run.setStatus(WorkflowRunStatus.IN_PROGRESS);
      run.setStartedDate(new Date());
      run.setLastReportDate(run.getStartedDate());
      run.setValidateSchema(validateSchema);
      run.setExample(example);
      run.setOrigin(origin);
      WorkflowResult launched = workflowResultRepository.saveNumbered(run);
      try {
         runner.setWorkflowMinionUrl(configuredWorkflowMinionUrl());
         runner.launch(new WorkflowRunnerContext(launched.getId(), workflowId, workflowContent, givenInputs,
               targets(reached, baseUrls, validateSchema), launched.getTimeout(), authorizationOf(secret),
               validateSchema));
      } catch (WorkflowRunException wre) {
         log.warn("Run {} of workflow {} was not handed to the Arazzo minion: {} ({})", launched.getId(), workflowId,
               wre.getMessage(), wre.getCause() == null ? "no cause" : wre.getCause().toString());
         launched.setStatus(WorkflowRunStatus.FAILURE);
         launched.setMessage(wre.getMessage());
         WorkflowRunService.judgeExample(launched);
         workflowResultRepository.save(launched);
      }
      return launched;
   }

   /** For tests that need to point launches to a dedicated workflow minion endpoint. */
   public void setWorkflowMinionUrl(String workflowMinionUrl) {
      this.workflowMinionUrl = workflowMinionUrl;
   }

   /** The workflow minion URL, with a test-time override through the workflow-minion.url system property. */
   private String configuredWorkflowMinionUrl() {
      String overridden = System.getProperty("workflow-minion.url");
      return overridden == null || overridden.isBlank() ? workflowMinionUrl : overridden;
   }

   /** The runner handling the format of this document. */
   private static WorkflowRunner runnerOf(WorkflowDocument document) throws WorkflowRunRefusedException {
      try {
         return WorkflowRunnerFactory.getWorkflowRunner(document.getFormat());
      } catch (WorkflowRunException wre) {
         throw new WorkflowRunRefusedException(wre.getMessage());
      }
   }

   /** A run refused by its format-specific runner never reaches the minion. */
   private static void checkRunnable(WorkflowRunner runner, String workflowContent, String workflowId)
         throws WorkflowRunRefusedException {
      try {
         runner.checkRunnable(workflowContent, workflowId);
      } catch (WorkflowRunException wre) {
         throw new WorkflowRunRefusedException(wre.getMessage());
      }
   }

   /**
    * The inputs a run of the workflow needs that are not given, or given as null; in the order the kernel gives them.
    */
   private Optional<ArazzoWorkflow> workflowOf(WorkflowDocument document, String workflowId) {
      return workflowDocumentService.workflowOf(document, workflowId);
   }

   /** The base URL of the Microcks mocks of the API a source is linked to, as Microcks encodes it. */
   private static String mocksOf(ResolvedSource source) {
      return "/rest/" + URLEncoder.encode(source.link().apiName(), StandardCharsets.UTF_8) + "/"
            + URLEncoder.encode(source.link().apiVersion(), StandardCharsets.UTF_8);
   }

   /**
    * Where each linked source is called: its mocks, or the base URL of its implementation. A source sent to its
    * implementation that the workflow does not call needs no base URL: it is then left out of the run.
    */
   private static Map<String, String> baseUrlsOf(WorkflowDocument document, String workflowId,
         List<ResolvedSource> linked, WorkflowRunImplementations implementations) throws WorkflowRunRefusedException {
      if (implementations != null && implementations.mixed()) {
         requireClearTargets(document, workflowId, linked, implementations);
      } else if (implementations != null) {
         requireLinkedSources(document, workflowId, linked, implementations.baseUrls().keySet());
      }
      List<String> called = document.calls(workflowId).stream().map(WorkflowStepOperation::sourceName).toList();
      Map<String, String> baseUrls = new LinkedHashMap<>();
      for (ResolvedSource source : linked) {
         String sourceName = source.link().sourceName();
         if (!onMocks(sourceName, implementations) && !called.contains(sourceName)
               && isBlank(implementations.baseUrls().get(sourceName))) {
            continue;
         }
         baseUrls.put(sourceName, onMocks(sourceName, implementations) ? mocksOf(source)
               : implementationOf(workflowId, sourceName, implementations.baseUrls().get(sourceName)));
      }
      return baseUrls;
   }

   /** A source goes to its mocks in a run on the mocks, and in a mixed run unless it is sent to its implementation. */
   private static boolean onMocks(String sourceName, WorkflowRunImplementations implementations) {
      if (implementations == null) {
         return true;
      }
      return implementations.mixed() && !WorkflowRunImplementations.IMPLEMENTATION
            .equals(implementations.perSource().getOrDefault(sourceName, WorkflowRunImplementations.MOCK));
   }

   /**
    * A mixed run must say clearly where each source goes: only linked sources, sent to {@code mock} or
    * {@code implementation}, and no base URL for a source sent to its mocks.
    */
   /** Refuses a run naming a source the document does not link: a base URL is never silently ignored. */
   private static void requireLinkedSources(WorkflowDocument document, String workflowId, List<ResolvedSource> linked,
         Collection<String> named) throws WorkflowRunRefusedException {
      List<String> linkedNames = linked.stream().map(source -> source.link().sourceName()).toList();
      for (String sourceName : named) {
         if (!linkedNames.contains(sourceName)) {
            throw new WorkflowRunRefusedException("Workflow " + workflowId + " cannot run: " + sourceName
                  + " is not a linked source of " + document.getTitle() + " " + document.getVersion());
         }
      }
   }

   private static void requireClearTargets(WorkflowDocument document, String workflowId, List<ResolvedSource> linked,
         WorkflowRunImplementations implementations) throws WorkflowRunRefusedException {
      String refusal = "Workflow " + workflowId + " cannot run: ";
      List<String> linkedNames = linked.stream().map(source -> source.link().sourceName()).toList();
      // The names first, those of perSource then those given a base URL, so that the refusal does not depend on order.
      requireLinkedSources(document, workflowId, linked,
            concat(implementations.perSource().keySet(), implementations.baseUrls().keySet()));
      for (Map.Entry<String, String> target : implementations.perSource().entrySet()) {
         if (target.getValue() == null) {
            throw new WorkflowRunRefusedException(refusal + "source " + target.getKey() + " is sent nowhere, say "
                  + WorkflowRunImplementations.MOCK + " or " + WorkflowRunImplementations.IMPLEMENTATION);
         }
         if (!WorkflowRunImplementations.MOCK.equals(target.getValue())
               && !WorkflowRunImplementations.IMPLEMENTATION.equals(target.getValue())) {
            throw new WorkflowRunRefusedException(
                  refusal + "source " + target.getKey() + " is sent to " + target.getValue() + ", not to "
                        + WorkflowRunImplementations.MOCK + " or " + WorkflowRunImplementations.IMPLEMENTATION);
         }
      }
      for (String sourceName : linkedNames) {
         if (onMocks(sourceName, implementations) && implementations.baseUrls().containsKey(sourceName)) {
            throw new WorkflowRunRefusedException(refusal + "source " + sourceName
                  + " is sent to its mocks and given the base URL of an implementation");
         }
      }
   }

   private static boolean isBlank(String value) {
      return value == null || value.isBlank();
   }

   /** The names of the first collection, then those of the second it does not hold. */
   private static List<String> concat(Collection<String> first, Collection<String> second) {
      List<String> names = new ArrayList<>(first);
      second.stream().filter(name -> !names.contains(name)).forEach(names::add);
      return names;
   }

   /** How the steps of a run reach their APIs. */
   private static WorkflowRunTarget targetOf(WorkflowRunImplementations implementations) {
      if (implementations == null) {
         return WorkflowRunTarget.MOCKS;
      }
      return implementations.mixed() ? WorkflowRunTarget.MIXED : WorkflowRunTarget.IMPLEMENTATIONS;
   }

   /** The base URL set for the implementation of a source, without its trailing slashes. */
   private static String implementationOf(String workflowId, String sourceName, String baseUrl)
         throws WorkflowRunRefusedException {
      String refusal = "Workflow " + workflowId + " cannot run against implementations: ";
      if (baseUrl == null || baseUrl.isBlank()) {
         throw new WorkflowRunRefusedException(refusal + "no base URL for source " + sourceName);
      }
      String implementation = baseUrl.strip().replaceAll("/+$", "");
      if (!ABSOLUTE_HTTP_URL.matcher(implementation).matches()) {
         throw new WorkflowRunRefusedException(refusal + "the base URL of source " + sourceName
               + " is not an absolute http or https URL: " + implementation);
      }
      return implementation;
   }

   /** The secret chosen for the calls of a run, looked up by its name as contract tests do; null for none. */
   private Secret secretOf(WorkflowRunImplementations implementations) throws WorkflowRunRefusedException {
      if (implementations == null || implementations.secretName() == null) {
         return null;
      }
      String secretName = implementations.secretName();
      List<Secret> secrets = secretRepository.findByName(secretName);
      if (secrets.isEmpty()) {
         throw new WorkflowRunRefusedException(String.format(
               "Secret '%s' not found. Please ensure the secret exists before running the workflow.", secretName));
      }
      return secrets.get(0);
   }

   /** The authorization a secret defines, as the minion applies it to every call; null for no secret. */
   private static WorkflowRunRequest.Secret authorizationOf(Secret secret) {
      return secret == null ? null
            : new WorkflowRunRequest.Secret(secret.getName(), secret.getUsername(), secret.getPassword(),
                  secret.getToken(), secret.getTokenHeader());
   }

   private Map<String, WorkflowRunRequest.Source> targets(List<ResolvedSource> linked, Map<String, String> baseUrls,
         boolean validateSchema) {
      Map<String, WorkflowRunRequest.Source> targets = new LinkedHashMap<>();
      for (ResolvedSource source : linked) {
         String contract = workflowDocumentService.openApiContractOf(source);
         JsonNode parsed = contract == null ? null : parseContract(contract);
         Map<String, WorkflowRunRequest.Operation> operations = new LinkedHashMap<>();
         for (WorkflowStepOperation operation : source.operations().values()) {
            operations.put(operation.operationId(), new WorkflowRunRequest.Operation(operation.method(),
                  operation.path(), WorkflowRequestMediaTypes.of(parsed, operation.method(), operation.path())));
         }
         // The contract is sent only when the minion validates the responses against it, with the URL its relative
         // references resolve against.
         String validated = validateSchema ? contract : null;
         targets.put(source.link().sourceName(), new WorkflowRunRequest.Source(baseUrls.get(source.link().sourceName()),
               operations, validated, validated == null ? null : validationResourceUrl));
      }
      return targets;
   }

   /** The contract as a tree; null when it cannot be read, which leaves the media types of its operations unknown. */
   private static JsonNode parseContract(String contract) {
      try {
         return ObjectMapperFactory.getYamlObjectMapper().readTree(contract);
      } catch (JsonProcessingException jpe) {
         return null;
      }
   }
}
