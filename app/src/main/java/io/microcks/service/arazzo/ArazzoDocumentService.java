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
package io.microcks.service.arazzo;

import io.microcks.artifact.MockRepositoryImportException;
import io.microcks.artifact.arazzo.ArazzoDescription;
import io.microcks.artifact.arazzo.ArazzoDocumentReader;
import io.microcks.artifact.arazzo.ArazzoOperationCall;
import io.microcks.artifact.arazzo.ArazzoStep;
import io.microcks.artifact.arazzo.ArazzoWorkflow;
import io.microcks.artifact.arazzo.ArazzoWorkflowReader;
import io.microcks.artifact.arazzo.UnsupportedArazzoDocumentException;
import io.microcks.domain.Resource;
import io.microcks.domain.ResourceType;
import io.microcks.domain.Service;
import io.microcks.domain.ServiceRef;
import io.microcks.domain.workflow.WorkflowModel.WorkflowDefinition;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.workflow.WorkflowModel.WorkflowFormat;
import io.microcks.domain.workflow.WorkflowResource;
import io.microcks.domain.workflow.WorkflowModel.WorkflowSource;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStep;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepOperation;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepParameter;
import io.microcks.repository.ResourceRepository;
import io.microcks.repository.ServiceRepository;
import io.microcks.repository.workflow.DuplicateKeys;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowExampleRepository;
import io.microcks.repository.workflow.WorkflowResourceRepository;
import io.microcks.service.workflow.WorkflowRunHistoryService;
import io.microcks.service.workflow.view.WorkflowDocumentSummary;
import io.microcks.service.workflow.view.WorkflowRunSummary;
import io.microcks.service.workflow.view.WorkflowSourceLink;
import io.microcks.service.workflow.view.WorkflowStatus;
import io.microcks.util.ObjectMapperFactory;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.util.ArrayList;
import java.util.regex.Pattern;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Service bean for common processing around Arazzo documents.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class ArazzoDocumentService {

   private static final String ARAZZO_METADATA_KIND = "ArazzoMetadata";
   private static final String ARAZZO_EXAMPLES_KIND = "ArazzoExamples";
   private static final String NO_API_NAME_AND_VERSION = "no API name and version for this source";
   private static final int MAX_IMPORT_ATTEMPTS = 5;

   private final WorkflowDocumentRepository workflowDocumentRepository;
   private final WorkflowResourceRepository workflowResourceRepository;
   private final WorkflowExampleRepository workflowExampleRepository;
   private final ServiceRepository serviceRepository;
   private final ResourceRepository resourceRepository;
   private final WorkflowRunHistoryService workflowRunHistoryService;

   /**
    * Build a new ArazzoDocumentService with its required dependencies.
    * @param workflowDocumentRepository The repository of imported Arazzo documents
    * @param workflowResourceRepository The repository of the raw Arazzo documents
    * @param workflowExampleRepository  The repository of the examples of the workflows
    * @param serviceRepository          The repository of the APIs the source descriptions are linked to
    * @param resourceRepository         The repository of the contracts that define the operations of these APIs
    * @param workflowRunHistoryService  The service reading the runs history, for the last run of each workflow
    */
   @Inject
   public ArazzoDocumentService(WorkflowDocumentRepository workflowDocumentRepository,
         WorkflowResourceRepository workflowResourceRepository, WorkflowExampleRepository workflowExampleRepository,
         ServiceRepository serviceRepository, ResourceRepository resourceRepository,
         WorkflowRunHistoryService workflowRunHistoryService) {
      this.workflowDocumentRepository = workflowDocumentRepository;
      this.workflowResourceRepository = workflowResourceRepository;
      this.workflowExampleRepository = workflowExampleRepository;
      this.serviceRepository = serviceRepository;
      this.resourceRepository = resourceRepository;
      this.workflowRunHistoryService = workflowRunHistoryService;
   }

   /**
    * Tell whether an uploaded artifact is an Arazzo document, to import it with this service rather than as an API.
    * @param content The artifact as uploaded
    * @return Whether the artifact is an Arazzo document
    */
   public boolean isArazzoDocument(String content) {
      try {
         return ArazzoDocumentReader.isArazzoDocument(ObjectMapperFactory.getYamlObjectMapper().readTree(content));
      } catch (JsonProcessingException jpe) {
         // A document that starts with its arazzo version is one, even unreadable: it is refused as an Arazzo document
         // that cannot be parsed, rather than read as an API contract.
         return content != null && DECLARES_ARAZZO.matcher(content).lookingAt();
      }
   }

   /** The first key of a YAML or JSON document is arazzo, after comments and blank lines. */
   private static final Pattern DECLARES_ARAZZO = Pattern
         .compile("(?:\\s*(?:#[^\\n]*)?\\n)*\\s*\\{?\\s*[\"']?arazzo[\"']?\\s*:");

   /**
    * Tell whether an uploaded artifact is an ArazzoMetadata, to import it with this service rather than as an API.
    * @param content The artifact as uploaded
    * @return Whether the artifact is an ArazzoMetadata
    */
   public boolean isArazzoMetadata(String content) {
      return isOfKind(content, ARAZZO_METADATA_KIND);
   }

   /**
    * Tell whether an uploaded artifact is an ArazzoExamples, to import it with this service rather than as an API.
    * @param content The artifact as uploaded
    * @return Whether the artifact is an ArazzoExamples
    */
   public boolean isArazzoExamples(String content) {
      return isOfKind(content, ARAZZO_EXAMPLES_KIND);
   }

   private static boolean isOfKind(String content, String kind) {
      try {
         return kind.equals(ObjectMapperFactory.getYamlObjectMapper().readTree(content).path("kind").asText());
      } catch (JsonProcessingException jpe) {
         return false;
      }
   }

   /**
    * Import an Arazzo document so that its workflows are kept in Microcks.
    * @param content The document as uploaded, in YAML or JSON
    * @return The imported document
    * @throws MockRepositoryImportException if the document cannot be imported
    */
   public WorkflowDocument importArazzoDocument(String content) throws MockRepositoryImportException {
      return importArazzoDocument(content, null);
   }

   /**
    * Import an Arazzo document uploaded from a file, so that its workflows are kept in Microcks with that file name.
    * Importing the document again keeps the links of its sources and its examples.
    * @param content        The document as uploaded, in YAML or JSON
    * @param sourceArtifact The name of the file the document was uploaded from; null when it is not known
    * @return The imported document
    * @throws MockRepositoryImportException if the document cannot be imported
    */
   public WorkflowDocument importArazzoDocument(String content, String sourceArtifact)
         throws MockRepositoryImportException {
      return save(document(parse(content)), content, sourceArtifact);
   }

   /**
    * Read an Arazzo document without storing it: its workflows with the operation each step calls, and its source
    * descriptions, linked to no API.
    * @param parsed The document, parsed from YAML or JSON
    * @return The document, not stored yet
    * @throws MockRepositoryImportException if the document is outside of the subset Microcks supports
    */
   static WorkflowDocument document(JsonNode parsed) throws MockRepositoryImportException {
      ArazzoDescription description = read(parsed);
      WorkflowDocument document = new WorkflowDocument();
      document.setTitle(description.title());
      document.setVersion(description.version());
      document.setFormat(WorkflowFormat.ARAZZO);
      document.setFormatVersion(ArazzoDocumentReader.arazzoVersion(parsed));
      document
            .setWorkflows(
                  description.workflowIds().stream()
                        .map(workflowId -> new WorkflowDefinition(workflowId, ArazzoWorkflowReader
                              .workflow(parsed, workflowId).map(ArazzoDocumentService::stepsOf).orElse(List.of())))
                        .toList());
      LinkedHashMap<String, WorkflowSource> sources = new LinkedHashMap<>();
      ArazzoDocumentReader.sourceDescriptionNames(parsed)
            .forEach(sourceName -> sources.put(sourceName, new WorkflowSource(null, null)));
      document.setSources(sources);
      return document;
   }

   private static List<WorkflowStep> stepsOf(ArazzoWorkflow workflow) {
      return workflow.steps().stream()
            .map(step -> new WorkflowStep(step.stepId(), declaredOf(step.call()), step.parameters().stream()
                  .map(parameter -> new WorkflowStepParameter(parameter.name(), parameter.in(), parameter.value()))
                  .toList(), step.requestBody() == null ? Map.of() : step.requestBody().replacements(), step.outputs()))
            .toList();
   }

   /**
    * Store a document read by {@link #document(JsonNode)}, with its raw contract. A document already imported with the
    * same title and version is updated: it keeps the links of the sources it still describes, and its examples.
    * @param document       The document to store
    * @param content        The document as uploaded
    * @param sourceArtifact The name of the file the document was uploaded from; null when it is not known
    * @return The stored document
    */
   WorkflowDocument save(WorkflowDocument document, String content, String sourceArtifact) {
      for (int attempt = 1;; attempt++) {
         try {
            return saveOnce(document, content, sourceArtifact);
         } catch (RuntimeException re) {
            // The same document was imported at the same time and won, as the unique indexes tell: this import now
            // finds it and updates it.
            if (!DuplicateKeys.isDuplicateKey(re) || attempt == MAX_IMPORT_ATTEMPTS) {
               throw re;
            }
         }
      }
   }

   private WorkflowDocument saveOnce(WorkflowDocument document, String content, String sourceArtifact) {
      WorkflowDocument existing = workflowDocumentRepository.findByTitleAndVersion(document.getTitle(),
            document.getVersion());
      if (existing != null) {
         document.setId(existing.getId());
         document.setSources(document.sourcesLinkedTo(existing.links()));
      }
      document.setSourceArtifact(sourceArtifact);
      document.setImportDate(new Date());
      workflowDocumentRepository.persistOrUpdate(document);
      WorkflowResource resource = workflowResourceRepository.findMainByDocumentId(document.getId());
      if (resource == null) {
         resource = new WorkflowResource();
         resource.setDocumentId(document.getId());
         resource.setMainArtifact(true);
      }
      resource.setName(sourceArtifact == null ? document.getTitle() + "-" + document.getVersion() : sourceArtifact);
      resource.setFormat(document.getFormat());
      resource.setContent(content);
      resource.setSourceArtifact(sourceArtifact);
      workflowResourceRepository.persistOrUpdate(resource);
      return document;
   }

   /**
    * @param document An imported Arazzo document
    * @return The document as it was imported, read from its raw contract; null when it has none
    */
   public String contentOf(WorkflowDocument document) {
      WorkflowResource resource = document.getId() == null ? null
            : workflowResourceRepository.findMainByDocumentId(document.getId());
      return resource == null ? null : resource.getContent();
   }

   /**
    * @param document An imported Arazzo document
    * @return The document as it was imported, parsed; a missing node when it has no contract or it cannot be read
    */
   JsonNode parsedContentOf(WorkflowDocument document) {
      String content = contentOf(document);
      return content == null ? MissingNode.getInstance() : ArazzoWorkflowService.parse(content);
   }

   /**
    * A workflow of an imported document, read from its raw contract.
    * @param document   An imported Arazzo document
    * @param workflowId The id of one of its workflows
    * @return The workflow; empty if the document has no contract or no such workflow
    */
   Optional<ArazzoWorkflow> workflowOf(WorkflowDocument document, String workflowId) {
      return ArazzoWorkflowReader.workflow(parsedContentOf(document), workflowId);
   }

   /**
    * List the imported Arazzo documents, with the APIs their source descriptions are linked to and their workflows.
    * @param apiName The name of an API to list only the documents with a source description mapped to it; null to list
    *                every document
    * @return The summary of each listed document
    */
   public List<WorkflowDocumentSummary> getDocumentSummaries(String apiName) {
      List<WorkflowDocumentSummary> summaries = new ArrayList<>();
      for (WorkflowDocument document : workflowDocumentRepository.findAllSorted()) {
         Map<String, ResolvedSource> sources = resolveSources(document);
         if (apiName == null || mapsToApi(sources, apiName)) {
            summaries.add(summary(document, sources));
         }
      }
      return summaries;
   }

   /**
    * Find an imported Arazzo document by its id, or by its title and version, as the id of a Microcks API can be given.
    * @param documentId The id of the document, or its title and version as {@code <title>:<version>}, cut at the last
    *                   colon so that a title may hold some, a + standing for a space in the title
    * @return The document, empty if none
    */
   public Optional<WorkflowDocument> getDocument(String documentId) {
      if (documentId.contains(":")) {
         String title = documentId.substring(0, documentId.lastIndexOf(':')).replace('+', ' ');
         String version = documentId.substring(documentId.lastIndexOf(':') + 1);
         return Optional.ofNullable(workflowDocumentRepository.findByTitleAndVersion(title, version));
      }
      return workflowDocumentRepository.findByIdOptional(documentId);
   }

   /** A document uses an API when its ArazzoMetadata maps one of its sources to it, whether this API exists or not. */
   private static boolean mapsToApi(Map<String, ResolvedSource> sources, String apiName) {
      return sources.values().stream().anyMatch(source -> apiName.equals(source.link().apiName()));
   }

   /**
    * @param document An imported Arazzo document
    * @return Its summary, with the APIs its source descriptions are linked to and its workflows
    */
   WorkflowDocumentSummary summary(WorkflowDocument document) {
      return summary(document, resolveSources(document));
   }

   private WorkflowDocumentSummary summary(WorkflowDocument document, Map<String, ResolvedSource> sources) {
      List<WorkflowDocumentSummary.Source> sourceSummaries = sources.values().stream().map(ResolvedSource::summary)
            .toList();
      JsonNode content = parsedContentOf(document);
      Map<String, String> descriptions = ArazzoDocumentReader.workflowDescriptions(content);
      List<WorkflowDocumentSummary.Workflow> workflowSummaries = statuses(document, content, sources).stream()
            .map(status -> {
               WorkflowRunSummary lastRun = workflowRunHistoryService.getLastRun(document.getId(), status.workflowId());
               return new WorkflowDocumentSummary.Workflow(status, descriptions.get(status.workflowId()),
                     document.calls(status.workflowId()).size(), WorkflowRunHistoryService.lastResult(lastRun),
                     lastRun);
            }).toList();
      return new WorkflowDocumentSummary(document.getId(), document.getTitle(), document.getVersion(),
            document.getFormat(), document.getFormatVersion(), document.getSourceArtifact(), document.getImportDate(),
            sourceSummaries, workflowSummaries);
   }

   /**
    * Import an ArazzoMetadata, that gives the Microcks API name and version of each source description of the Arazzo
    * document with the same title and version, which must be imported first: the links are merged into that document,
    * replacing its existing links.
    * @param content The ArazzoMetadata as uploaded, in YAML or JSON
    * @return The document the ArazzoMetadata links the sources of
    * @throws MockRepositoryImportException if the ArazzoMetadata cannot be imported
    */
   public WorkflowDocument importArazzoMetadata(String content) throws MockRepositoryImportException {
      JsonNode artifact = parse(content);
      String name = requiredMetadata(artifact, "name", ARAZZO_METADATA_KIND);
      String version = requiredMetadata(artifact, "version", ARAZZO_METADATA_KIND);
      WorkflowDocument document = workflowDocumentRepository.findByTitleAndVersion(name, version);
      if (document == null) {
         throw new MockRepositoryImportException(
               "Import the Arazzo document " + name + " " + version + " before its metadata");
      }
      Map<String, ServiceRef> links = new HashMap<>();
      for (Map.Entry<String, JsonNode> source : artifact.path("sources").properties()) {
         links.put(source.getKey(), new ServiceRef(null, source.getValue().path("name").asText(),
               source.getValue().path("version").asText()));
      }
      return saveSources(document, links);
   }

   /**
    * Import an ArazzoExamples, that records examples of the workflows of the Arazzo document with the same title and
    * version, which must be imported first. Importing the file again replaces the examples it gave before, the examples
    * of the other files of the document being kept.
    * @param content The ArazzoExamples as uploaded, in YAML or JSON
    * @return The document the ArazzoExamples records examples of
    * @throws MockRepositoryImportException if the ArazzoExamples cannot be imported
    */
   public WorkflowDocument importArazzoExamples(String content) throws MockRepositoryImportException {
      return importArazzoExamples(content, null);
   }

   /**
    * Import an ArazzoExamples uploaded from a file, as {@link #importArazzoExamples(String)} does.
    * @param content        The ArazzoExamples as uploaded, in YAML or JSON
    * @param sourceArtifact The name of the file the ArazzoExamples was uploaded from; null when it is not known
    * @return The document the ArazzoExamples records examples of
    * @throws MockRepositoryImportException if the ArazzoExamples cannot be imported
    */
   public WorkflowDocument importArazzoExamples(String content, String sourceArtifact)
         throws MockRepositoryImportException {
      JsonNode artifact = parse(content);
      String name = requiredMetadata(artifact, "name", ARAZZO_EXAMPLES_KIND);
      String version = requiredMetadata(artifact, "version", ARAZZO_EXAMPLES_KIND);
      WorkflowDocument document = workflowDocumentRepository.findByTitleAndVersion(name, version);
      if (document == null) {
         throw new MockRepositoryImportException(
               "Import the Arazzo document " + name + " " + version + " before its examples");
      }
      List<WorkflowExample> examples = ArazzoExamplesReader.read(artifact.path("workflows"), parsedContentOf(document));
      workflowExampleRepository.deleteByDocumentIdAndSourceArtifact(document.getId(), sourceArtifact);
      for (WorkflowExample example : examples) {
         example.setDocumentId(document.getId());
         example.setSourceArtifact(sourceArtifact);
         workflowExampleRepository.persist(example);
      }
      return document;
   }

   /**
    * Store the links of the source descriptions of an Arazzo document in the document, replacing the existing links.
    * @param document The Arazzo document
    * @param links    The Microcks API each linked source description is linked to, by name; a source absent or mapped
    *                 to null is linked to no API
    * @return The document, with these links
    */
   WorkflowDocument saveSources(WorkflowDocument document, Map<String, ServiceRef> links) {
      document.setSources(document.sourcesLinkedTo(links));
      workflowDocumentRepository.persistOrUpdate(document);
      return document;
   }

   /**
    * @param document   An imported Arazzo document
    * @param workflowId The id of a workflow of that document
    * @return The recorded examples of that workflow, in the order they were imported
    */
   public List<WorkflowExample> getExamples(WorkflowDocument document, String workflowId) {
      return workflowExampleRepository.findByDocumentIdAndWorkflowId(document.getId(), workflowId);
   }

   /** An artifact is matched to its Arazzo document by its metadata name and version: without them, it is refused. */
   private static String requiredMetadata(JsonNode artifact, String field, String kind)
         throws MockRepositoryImportException {
      String value = artifact.path("metadata").path(field).asText();
      if (value.isBlank()) {
         throw new MockRepositoryImportException("Invalid " + kind + ": metadata." + field + " is required");
      }
      return value;
   }

   /**
    * Link each source description of an Arazzo document to the Microcks API its ArazzoMetadata gives the name and
    * version of.
    * @param title   The title of the Arazzo document
    * @param version The version of the Arazzo document
    * @return The link of each source description, in the order of the document
    */
   public List<WorkflowSourceLink> getSourceLinks(String title, String version) {
      return resolveSources(workflowDocumentRepository.findByTitleAndVersion(title, version)).values().stream()
            .map(ResolvedSource::link).toList();
   }

   /**
    * Tell, for each workflow of an Arazzo document, whether it can run against the APIs of Microcks.
    * @param title   The title of the Arazzo document
    * @param version The version of the Arazzo document
    * @return The status of each workflow, in the order of the document
    */
   public List<WorkflowStatus> getWorkflowStatuses(String title, String version) {
      WorkflowDocument document = workflowDocumentRepository.findByTitleAndVersion(title, version);
      return statuses(document, parsedContentOf(document), resolveSources(document));
   }

   private static List<WorkflowStatus> statuses(WorkflowDocument document, JsonNode content,
         Map<String, ResolvedSource> sources) {
      return document.workflowIds().stream().map(
            workflowId -> withAsyncSteps(status(workflowId, document.calls(workflowId), sources), ArazzoWorkflowReader
                  .workflow(content, workflowId).map(ArazzoDocumentService::asyncStepIds).orElse(List.of())))
            .toList();
   }

   /**
    * @param workflow A workflow of an Arazzo document
    * @return The ids of its steps that send or receive messages, which the Arazzo minion does not run yet
    */
   static List<String> asyncStepIds(ArazzoWorkflow workflow) {
      return workflow.steps().stream().filter(step -> step.messaging() != null).map(ArazzoStep::stepId).toList();
   }

   /**
    * @param asyncStepIds The ids of the steps of a workflow that send or receive messages, at least one
    * @return Why the workflow cannot run until the Arazzo minion runs these steps
    */
   static String asyncStepsReason(List<String> asyncStepIds) {
      return "Async steps cannot be run yet: " + String.join(", ", asyncStepIds);
   }

   /**
    * @param status       Whether a workflow can run against the APIs its sources are linked to, else why
    * @param asyncStepIds The ids of the steps of that workflow that send or receive messages
    * @return The status, not runnable when the workflow has such steps, with that reason last
    */
   static WorkflowStatus withAsyncSteps(WorkflowStatus status, List<String> asyncStepIds) {
      if (asyncStepIds.isEmpty()) {
         return status;
      }
      List<String> reasons = new ArrayList<>(status.reasons());
      reasons.add(asyncStepsReason(asyncStepIds));
      return new WorkflowStatus(status.workflowId(), false, reasons);
   }

   /**
    * A workflow is runnable when each of its steps calls an operation found in a linked API; else these are the
    * reasons, in the order of the steps, each given once.
    */
   static WorkflowStatus status(String workflowId, List<WorkflowStepOperation> calls,
         Map<String, ResolvedSource> sources) {
      Set<String> reasons = new LinkedHashSet<>();
      for (WorkflowStepOperation call : calls) {
         String reason = operationOf(call, sources).reason();
         if (reason != null) {
            reasons.add(reason);
         }
      }
      return new WorkflowStatus(workflowId, reasons.isEmpty(), List.copyOf(reasons));
   }

   /**
    * @param call    The operation a step calls
    * @param sources The source descriptions of the document, resolved
    * @return The operation found in the linked API, or why it is not found
    */
   static WorkflowStepOperation operationOf(WorkflowStepOperation call, Map<String, ResolvedSource> sources) {
      ResolvedSource source = sources.get(call.sourceName());
      WorkflowSourceLink link = source.link();
      String unlinkedReason = unlinkedReason(link);
      if (unlinkedReason != null) {
         return notFound(call, unlinkedReason);
      }
      if (call.channel() != null) {
         return channelOf(call, source);
      }
      WorkflowStepOperation operation = source.operations().get(call.operationId());
      if (operation == null) {
         return notFound(call,
               "Operation " + call.operationId() + " not found in " + link.apiName() + " " + link.apiVersion());
      }
      return operation;
   }

   /** A step on a channel sends or receives on the address of that channel in the AsyncAPI contract of its API. */
   private static WorkflowStepOperation channelOf(WorkflowStepOperation call, ResolvedSource source) {
      String address = source.channels().get(call.channel());
      if (address == null) {
         return notFound(call, "Channel " + call.channel() + " not found in " + source.link().apiName() + " "
               + source.link().apiVersion());
      }
      return new WorkflowStepOperation(call.sourceName(), null, null, null, null, address);
   }

   /**
    * @param link The link of a source description
    * @return Why the source is not linked, null when it is linked
    */
   static String unlinkedReason(WorkflowSourceLink link) {
      if (link.apiName() == null) {
         return NO_API_NAME_AND_VERSION;
      }
      if (!link.linked()) {
         return "API " + link.apiName() + " " + link.apiVersion() + " not found";
      }
      return null;
   }

   private static WorkflowStepOperation notFound(WorkflowStepOperation call, String reason) {
      return new WorkflowStepOperation(call.sourceName(), call.operationId(), null, null, reason, call.channel());
   }

   /** Resolve each source description of a document, in the order of the document. */
   Map<String, ResolvedSource> resolveSources(WorkflowDocument document) {
      return resolveSources(document.sourceNames(), document.links());
   }

   /**
    * Resolve source descriptions with the Microcks APIs they are linked to.
    * @param sourceNames The names of the source descriptions, in the order of the document
    * @param links       The Microcks API each linked source description is linked to, by name
    * @return Each source description resolved, in the order of the document
    */
   Map<String, ResolvedSource> resolveSources(List<String> sourceNames, Map<String, ServiceRef> links) {
      Map<String, ResolvedSource> sources = new LinkedHashMap<>();
      for (String sourceName : sourceNames) {
         sources.put(sourceName, resolve(sourceName, links.get(sourceName)));
      }
      return sources;
   }

   private ResolvedSource resolve(String sourceName, ServiceRef api) {
      if (api == null) {
         return new ResolvedSource(new WorkflowSourceLink(sourceName, null, null, false), null, Map.of(), Map.of());
      }
      Service service = serviceRepository.findByNameAndVersion(api.getName(), api.getVersion());
      if (service == null) {
         return new ResolvedSource(new WorkflowSourceLink(sourceName, api.getName(), api.getVersion(), false), null,
               Map.of(), Map.of());
      }
      Map<String, WorkflowStepOperation> operations = new HashMap<>();
      Map<String, String> channels = new HashMap<>();
      for (Resource resource : resourceRepository.findMainByServiceId(service.getId())) {
         if (resource.getType() == ResourceType.OPEN_API_SPEC) {
            operations.putAll(openApiOperations(sourceName, resource.getContent()));
         } else if (resource.getType() == ResourceType.ASYNC_API_SPEC) {
            JsonNode contract = readContract(resource.getContent());
            channels.putAll(asyncApiChannels(contract));
            operations.putAll(asyncApiOperations(sourceName, contract, channels));
         }
      }
      return new ResolvedSource(new WorkflowSourceLink(sourceName, api.getName(), api.getVersion(), true), service,
            operations, channels);
   }

   /**
    * The channels of an AsyncAPI contract, by name, with their address: AsyncAPI 3 gives a channel an address, its name
    * when it does not; AsyncAPI 2 names a channel by its address.
    */
   private static Map<String, String> asyncApiChannels(JsonNode contract) {
      Map<String, String> channels = new HashMap<>();
      for (Map.Entry<String, JsonNode> channel : contract.path("channels").properties()) {
         JsonNode address = channel.getValue().path("address");
         channels.put(channel.getKey(), address.isTextual() ? address.asText() : channel.getKey());
      }
      return channels;
   }

   /**
    * The operations of an AsyncAPI contract, by operationId, named as Microcks names them: by their action and their
    * name in AsyncAPI 3, where the name of an operation is its id; by their verb and their channel in AsyncAPI 2, where
    * a channel holds its publish and subscribe operations.
    */
   private static Map<String, WorkflowStepOperation> asyncApiOperations(String sourceName, JsonNode contract,
         Map<String, String> channels) {
      Map<String, WorkflowStepOperation> operations = new HashMap<>();
      if (contract.path("asyncapi").asText().startsWith("3.")) {
         for (Map.Entry<String, JsonNode> operation : contract.path("operations").properties()) {
            String channelRef = operation.getValue().path("channel").path("$ref").asText();
            operations.put(operation.getKey(),
                  new WorkflowStepOperation(sourceName, operation.getKey(),
                        operation.getValue().path("action").asText().toUpperCase(Locale.ROOT), operation.getKey(), null,
                        channels.get(channelRef.substring(channelRef.lastIndexOf('/') + 1))));
         }
         return operations;
      }
      for (Map.Entry<String, JsonNode> channel : contract.path("channels").properties()) {
         for (Map.Entry<String, JsonNode> operation : channel.getValue().properties()) {
            if (operation.getValue().has("operationId")) {
               String operationId = operation.getValue().path("operationId").asText();
               operations.put(operationId, new WorkflowStepOperation(sourceName, operationId,
                     operation.getKey().toUpperCase(Locale.ROOT), channel.getKey(), null, channel.getKey()));
            }
         }
      }
      return operations;
   }

   private static Map<String, WorkflowStepOperation> openApiOperations(String sourceName, String contract) {
      Map<String, WorkflowStepOperation> operations = new HashMap<>();
      for (Map.Entry<String, JsonNode> pathItem : readContract(contract).path("paths").properties()) {
         for (Map.Entry<String, JsonNode> operation : pathItem.getValue().properties()) {
            if (operation.getValue().has("operationId")) {
               String operationId = operation.getValue().path("operationId").asText();
               operations.put(operationId, new WorkflowStepOperation(sourceName, operationId,
                     operation.getKey().toUpperCase(Locale.ROOT), pathItem.getKey(), null, null));
            }
         }
      }
      return operations;
   }

   private static JsonNode readContract(String contract) {
      try {
         return ObjectMapperFactory.getYamlObjectMapper().readTree(contract);
      } catch (JsonProcessingException jpe) {
         // A contract that cannot be read defines no operation.
         return MissingNode.getInstance();
      }
   }

   /**
    * @param call The operation or channel a step calls, as the Arazzo document declares it
    * @return The same, before it is looked up in the contract of the linked API
    */
   static WorkflowStepOperation declaredOf(ArazzoOperationCall call) {
      return WorkflowStepOperation.declared(call.sourceName(), call.operationId(), call.channel());
   }

   /**
    * A source description with its link, the linked API (null when not linked), the operations the linked API defines,
    * by operationId, and the channels its AsyncAPI contract defines, by name, with their address.
    */
   record ResolvedSource(WorkflowSourceLink link, Service api, Map<String, WorkflowStepOperation> operations,
         Map<String, String> channels) {

      String serviceId() {
         return api == null ? null : api.getId();
      }

      WorkflowDocumentSummary.Source summary() {
         return api == null ? new WorkflowDocumentSummary.Source(link, null, null)
               : new WorkflowDocumentSummary.Source(link, api.getId(), api.getType());
      }
   }

   private static ArazzoDescription read(JsonNode document) throws MockRepositoryImportException {
      try {
         return ArazzoDocumentReader.read(document);
      } catch (UnsupportedArazzoDocumentException uade) {
         throw new MockRepositoryImportException(uade.getMessage(), uade);
      }
   }

   static JsonNode parse(String content) throws MockRepositoryImportException {
      try {
         return ObjectMapperFactory.getYamlObjectMapper().readTree(content);
      } catch (JsonProcessingException jpe) {
         throw new MockRepositoryImportException("Arazzo document cannot be parsed as YAML or JSON", jpe);
      }
   }
}
