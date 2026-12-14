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

import io.microcks.artifact.MockRepositoryImportException;
import io.microcks.artifact.arazzo.ArazzoArtifactReadException;
import io.microcks.artifact.arazzo.ArazzoArtifactReader;
import io.microcks.artifact.arazzo.ArazzoDocumentReader;
import io.microcks.artifact.arazzo.ArazzoOperationCall;
import io.microcks.artifact.arazzo.ArazzoStep;
import io.microcks.artifact.arazzo.ArazzoWorkflow;
import io.microcks.artifact.arazzo.ArazzoWorkflowReader;
import io.microcks.artifact.workflow.WorkflowImportException;
import io.microcks.artifact.workflow.WorkflowArtifactIdentity;
import io.microcks.artifact.workflow.WorkflowRepositoryImporter;
import io.microcks.artifact.workflow.WorkflowRepositoryImporterFactory;
import io.microcks.domain.Secret;
import io.microcks.domain.Resource;
import io.microcks.domain.ResourceType;
import io.microcks.domain.Service;
import io.microcks.domain.ServiceRef;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStep;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepOperation;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepResult;
import io.microcks.domain.workflow.WorkflowResource;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowSession;
import io.microcks.repository.RequestRepository;
import io.microcks.repository.ResourceRepository;
import io.microcks.repository.ResponseRepository;
import io.microcks.repository.ServiceRepository;
import io.microcks.repository.ServiceStateRepository;
import io.microcks.repository.workflow.DuplicateKeys;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowExampleRepository;
import io.microcks.repository.workflow.WorkflowResourceRepository;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.repository.workflow.WorkflowSessionRecordedCallRepository;
import io.microcks.repository.workflow.WorkflowSessionRepository;
import io.microcks.service.ArtifactInfo;
import io.microcks.service.workflow.view.WorkflowDocumentSummary;
import io.microcks.service.workflow.view.WorkflowImportAnalysis;
import io.microcks.service.workflow.view.WorkflowRunSummary;
import io.microcks.service.workflow.view.WorkflowSourceLink;
import io.microcks.service.workflow.view.WorkflowStatus;
import io.microcks.util.HTTPDownloader;
import io.microcks.util.ObjectMapperFactory;
import io.microcks.util.ReferenceResolver;
import io.microcks.util.RelativeReferenceURLBuilder;
import io.microcks.util.RelativeReferenceURLBuilderFactory;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import io.quarkus.panache.common.Sort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Workflow document lifecycle operations (import, update, deletion) and workflow artifact import orchestration.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowDocumentService {

   private static final Logger log = LoggerFactory.getLogger(WorkflowDocumentService.class);

   private static final String NO_API_NAME_AND_VERSION = "no API name and version for this source";
   private static final String NOT_AN_ARAZZO_DOCUMENT = "Not an Arazzo document: it declares no arazzo version";
   private static final int MAX_IMPORT_ATTEMPTS = 5;
   /** The first key of a YAML or JSON workflow document is arazzo, after comments and blank lines. */
   private static final Pattern DECLARES_ARAZZO = Pattern
         .compile("(?:\\s*(?:#[^\\n]*)?\\n)*\\s*\\{?\\s*[\"']?arazzo[\"']?\\s*:");

   private final WorkflowDocumentRepository workflowDocumentRepository;
   private final WorkflowResourceRepository workflowResourceRepository;
   private final WorkflowExampleRepository workflowExampleRepository;
   private final ServiceRepository serviceRepository;
   private final ResourceRepository resourceRepository;
   private final WorkflowResultRepository workflowResultRepository;
   private final WorkflowSessionRepository workflowSessionRepository;
   private final WorkflowSessionRecordedCallRepository workflowSessionRecordedCallRepository;
   private final RequestRepository requestRepository;
   private final ResponseRepository responseRepository;
   private final ServiceStateRepository serviceStateRepository;
   private final WorkflowRunService workflowRunService;
   private final WorkflowSourceMatcher workflowSourceMatcher;

   /**
    * Build a new WorkflowDocumentService with its required dependencies.
    * @param workflowDocumentRepository            The repository of imported workflow documents
    * @param workflowResourceRepository            The repository of their raw contracts
    * @param workflowExampleRepository             The repository of the examples of their workflows
    * @param serviceRepository                     The repository of the APIs their sources are linked to
    * @param resourceRepository                    The repository of the contracts of these APIs
    * @param workflowResultRepository              The repository of their runs
    * @param workflowSessionRepository             The repository of their sessions
    * @param workflowSessionRecordedCallRepository The repository of the calls their sessions recorded
    * @param requestRepository                     The repository of the requests the steps of the runs exchanged
    * @param responseRepository                    The repository of the responses the steps of the runs exchanged
    * @param serviceStateRepository                The repository of the state their sessions kept for the APIs
    * @param workflowRunService                    To summarise the last runs of their workflows
    * @param workflowSourceMatcher                 To match their sources with the APIs of Microcks
    */
   @Inject
   public WorkflowDocumentService(WorkflowDocumentRepository workflowDocumentRepository,
         WorkflowResourceRepository workflowResourceRepository, WorkflowExampleRepository workflowExampleRepository,
         ServiceRepository serviceRepository, ResourceRepository resourceRepository,
         WorkflowResultRepository workflowResultRepository, WorkflowSessionRepository workflowSessionRepository,
         WorkflowSessionRecordedCallRepository workflowSessionRecordedCallRepository,
         RequestRepository requestRepository, ResponseRepository responseRepository,
         ServiceStateRepository serviceStateRepository, WorkflowRunService workflowRunService,
         WorkflowSourceMatcher workflowSourceMatcher) {
      this.workflowDocumentRepository = workflowDocumentRepository;
      this.workflowResourceRepository = workflowResourceRepository;
      this.workflowExampleRepository = workflowExampleRepository;
      this.serviceRepository = serviceRepository;
      this.resourceRepository = resourceRepository;
      this.workflowResultRepository = workflowResultRepository;
      this.workflowSessionRepository = workflowSessionRepository;
      this.workflowSessionRecordedCallRepository = workflowSessionRecordedCallRepository;
      this.requestRepository = requestRepository;
      this.responseRepository = responseRepository;
      this.serviceStateRepository = serviceStateRepository;
      this.workflowRunService = workflowRunService;
      this.workflowSourceMatcher = workflowSourceMatcher;
   }

   /** Whether an uploaded artifact is an Arazzo document to import as a workflow document. */
   public boolean isArazzoDocument(String content) {
      try {
         return workflowImporter(content).getWorkflowDocument().isPresent();
      } catch (WorkflowImportException wie) {
         // A document that starts with its arazzo version is one, even unreadable: it is refused as an Arazzo
         // document that cannot be parsed, rather than read as an API contract.
         return content != null && DECLARES_ARAZZO.matcher(content).lookingAt();
      }
   }

   /** Whether an uploaded artifact is a workflow metadata overlay. */
   public boolean isWorkflowMetadata(String content) {
      try {
         return workflowImporter(content).getWorkflowMetadataLinks().isPresent();
      } catch (WorkflowImportException wie) {
         return false;
      }
   }

   /** Whether an uploaded artifact is a workflow examples overlay. */
   public boolean isWorkflowExamples(String content) {
      try {
         WorkflowRepositoryImporter importer = workflowImporter(content);
         return importer.getWorkflowArtifactIdentity().isPresent() && importer.getWorkflowMetadataLinks().isEmpty();
      } catch (WorkflowImportException wie) {
         return false;
      }
   }

   /** Import an Arazzo workflow document from uploaded content. */
   public WorkflowDocument importArazzoDocument(String content) throws MockRepositoryImportException {
      return importArazzoDocument(content, null);
   }

   /**
    * Import an Arazzo workflow document from uploaded content, tracking its source artifact name when provided.
    */
   public WorkflowDocument importArazzoDocument(String content, String sourceArtifact)
         throws MockRepositoryImportException {
      return save(read(content).document(), content, sourceArtifact);
   }

   /** Import a workflow metadata overlay and merge its source links into the target document. */
   public WorkflowDocument importWorkflowMetadata(String content) throws MockRepositoryImportException {
      try {
         return importWorkflowMetadata(workflowImporter(content));
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   /** Import a workflow examples overlay and replace examples from that source artifact. */
   public WorkflowDocument importWorkflowExamples(String content) throws MockRepositoryImportException {
      return importWorkflowExamples(content, null);
   }

   /** Import a workflow examples overlay coming from a named source artifact. */
   public WorkflowDocument importWorkflowExamples(String content, String sourceArtifact)
         throws MockRepositoryImportException {
      try {
         return importWorkflowExamples(workflowImporter(content), sourceArtifact);
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   private WorkflowDocument importWorkflowMetadata(WorkflowRepositoryImporter importer)
         throws MockRepositoryImportException {
      Map<String, ServiceRef> links = metadataLinks(importer)
            .orElseThrow(() -> new MockRepositoryImportException("Workflow metadata links are missing"));
      return saveSources(overlayTarget(identity(importer), "metadata"), links);
   }

   private WorkflowDocument importWorkflowExamples(WorkflowRepositoryImporter importer, String sourceArtifact)
         throws MockRepositoryImportException {
      WorkflowDocument document = overlayTarget(identity(importer), "examples");
      List<WorkflowExample> examples = examples(importer, document)
            .orElseThrow(() -> new MockRepositoryImportException("Workflow examples are missing"));
      return saveExamples(document, examples, sourceArtifact);
   }

   /** The imported document an overlay completes, which must have been imported before it. */
   private WorkflowDocument overlayTarget(WorkflowArtifactIdentity identity, String overlay)
         throws MockRepositoryImportException {
      WorkflowDocument document = workflowDocumentRepository.findByTitleAndVersion(identity.name(), identity.version());
      if (document == null) {
         throw new MockRepositoryImportException(
               "Import the Arazzo document " + identity.name() + " " + identity.version() + " before its " + overlay);
      }
      return document;
   }

   private WorkflowDocument saveExamples(WorkflowDocument document, List<WorkflowExample> examples,
         String sourceArtifact) {
      workflowExampleRepository.deleteByDocumentIdAndSourceArtifact(document.getId(), sourceArtifact);
      for (WorkflowExample example : examples) {
         example.setDocumentId(document.getId());
         example.setSourceArtifact(sourceArtifact);
         workflowExampleRepository.persist(example);
      }
      return document;
   }

   public WorkflowImportAnalysis analyseDocument(String content, Map<String, ServiceRef> links) {
      Candidate candidate;
      try {
         candidate = read(content);
      } catch (MockRepositoryImportException mrie) {
         return WorkflowImportAnalysis.refused(mrie.getMessage(), apis());
      }
      Map<String, WorkflowImportAnalysis.Match> matches = new LinkedHashMap<>();
      candidate.declaredUrls().forEach((sourceName, url) -> matches.put(sourceName, workflowSourceMatcher.match(url)));
      return analyse(candidate, matches, links == null ? matchedLinks(matches) : links);
   }

   public WorkflowImportAnalysis analyseImportedDocument(String documentId, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      WorkflowDocument document = workflowDocumentRepository.findByIdOptional(documentId).orElse(null);
      if (document == null) {
         return null;
      }
      String content = contentOf(document);
      Map<String, String> declaredUrls = sourceDescriptionUrls(content);
      Candidate candidate = new Candidate(document, content, declaredUrls);
      Map<String, WorkflowImportAnalysis.Match> matches = new LinkedHashMap<>();
      candidate.declaredUrls().forEach((sourceName, url) -> matches.put(sourceName,
            workflowSourceMatcher.match(document.urlOf(sourceName) == null ? url : document.urlOf(sourceName))));
      Map<String, ServiceRef> chosenLinks = links;
      if (chosenLinks == null) {
         chosenLinks = matchedLinks(matches);
         chosenLinks.putAll(storedLinks(document));
      }
      return analyse(candidate, matches, chosenLinks);
   }

   public WorkflowDocumentSummary importDocument(String content, String fileName, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      Candidate candidate = read(content);
      WorkflowDocument document = candidate.document();
      Map<String, ServiceRef> linkedSources = linkedSources(document, links);
      expectedLinks(matchesOf(candidate)).forEach(linkedSources::putIfAbsent);
      WorkflowDocument imported = save(document, content, fileName);
      return summary(saveSources(imported, linkedSources));
   }

   public WorkflowDocumentSummary relinkSources(String documentId, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      WorkflowDocument document = workflowDocumentRepository.findByIdOptional(documentId).orElse(null);
      if (document == null) {
         return null;
      }
      return summary(saveSources(document, linkedSources(document, links)));
   }

   private WorkflowDocument importUploadedDocument(String content, String fileName)
         throws MockRepositoryImportException {
      Map<String, ServiceRef> expectedLinks = expectedLinks(matchesOf(read(content)));
      WorkflowDocument imported = save(read(content).document(), content, fileName);
      if (!expectedLinks.isEmpty() && storedLinks(imported).isEmpty()) {
         return saveSources(imported, expectedLinks);
      }
      return imported;
   }

   private WorkflowDocument importRepositoryDocument(String content, String fileName, ReferenceResolver repository)
         throws MockRepositoryImportException {
      Candidate candidate = read(content);
      Map<String, WorkflowImportAnalysis.Match> matches = new LinkedHashMap<>();
      Map<String, String> sourceUrls = new LinkedHashMap<>();
      try {
         candidate.declaredUrls().forEach((sourceName, url) -> {
            sourceUrls.put(sourceName, WorkflowSourceMatcher.resolve(url, repository));
            matches.put(sourceName, workflowSourceMatcher.match(url, repository));
         });
      } finally {
         repository.cleanResolvedReferences();
      }
      candidate.document().setSources(candidate.document().sourcesReadAt(sourceUrls));
      WorkflowDocument imported = save(candidate.document(), content, fileName);
      Map<String, ServiceRef> expectedLinks = expectedLinks(matches);
      if (!expectedLinks.isEmpty() && storedLinks(imported).isEmpty()) {
         saveSources(imported, expectedLinks);
      }
      return imported;
   }

   /**
    * Import workflow definitions from a repository URL, similarly to ServiceService import API.
    * @param repositoryUrl        The workflow repository URL.
    * @param repositorySecret     The optional secret for authenticating against repository.
    * @param disableSSLValidation Whether SSL certificates validation should be turned off.
    * @return The imported workflow document when this is a workflow artifact, empty otherwise.
    * @throws MockRepositoryImportException if something goes wrong during import.
    */
   public Optional<WorkflowDocument> importWorkflowDefinition(String repositoryUrl, Secret repositorySecret,
         boolean disableSSLValidation, boolean mainArtifact) throws MockRepositoryImportException {
      File localFile;
      Map<String, List<String>> fileProperties = null;

      if (repositoryUrl.startsWith("http")) {
         try {
            HTTPDownloader.FileAndHeaders fileAndHeaders = HTTPDownloader
                  .handleHTTPDownloadToFileAndHeaders(repositoryUrl, repositorySecret, disableSSLValidation);
            localFile = fileAndHeaders.getLocalFile();
            fileProperties = fileAndHeaders.getResponseHeaders();
         } catch (IOException ioe) {
            throw new MockRepositoryImportException(repositoryUrl + " cannot be downloaded", ioe);
         }
      } else {
         localFile = new File(repositoryUrl);
      }

      RelativeReferenceURLBuilder referenceURLBuilder = RelativeReferenceURLBuilderFactory
            .getRelativeReferenceURLBuilder(fileProperties);
      String artifactName = referenceURLBuilder.getFileName(repositoryUrl, fileProperties);
      ReferenceResolver referenceResolver = new ReferenceResolver(repositoryUrl, repositorySecret, disableSSLValidation,
            referenceURLBuilder);
      return importWorkflowDefinition(localFile, referenceResolver, new ArtifactInfo(artifactName, mainArtifact));
   }

   /**
    * Import workflow definitions from a file and resolver, similarly to ServiceService import API.
    * @param repositoryFile    The workflow artifact file.
    * @param referenceResolver The resolver to use during import.
    * @param artifactInfo      The artifact naming information used for source tracking.
    * @return The imported workflow document when this is a workflow artifact, empty otherwise.
    * @throws MockRepositoryImportException if something goes wrong during import.
    */
   public Optional<WorkflowDocument> importWorkflowDefinition(File repositoryFile, ReferenceResolver referenceResolver,
         ArtifactInfo artifactInfo) throws MockRepositoryImportException {
      String content = contentOf(repositoryFile);
      Optional<WorkflowRepositoryImporter> importer = detectWorkflowImporter(content);
      if (importer.isEmpty()) {
         return Optional.empty();
      }
      MockRepositoryImportException documentError;
      try {
         return Optional.of(referenceResolver == null ? importUploadedDocument(content, artifactInfo.getArtifactName())
               : importRepositoryDocument(content, artifactInfo.getArtifactName(), referenceResolver));
      } catch (MockRepositoryImportException mrie) {
         documentError = mrie;
      }

      WorkflowDocument merged = mergeOverlay(importer.get(), artifactInfo.getArtifactName());
      if (merged != null) {
         return Optional.of(merged);
      }
      throw documentError;
   }

   /** Merge workflow overlays (metadata and/or examples) carried by an artifact; null when it carries none. */
   private WorkflowDocument mergeOverlay(WorkflowRepositoryImporter importer, String sourceArtifact)
         throws MockRepositoryImportException {
      Optional<Map<String, ServiceRef>> links = metadataLinks(importer);
      Optional<WorkflowArtifactIdentity> identity;
      try {
         identity = importer.getWorkflowArtifactIdentity();
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
      if (identity.isEmpty()) {
         return null;
      }

      WorkflowDocument document = overlayTarget(identity.get(), links.isPresent() ? "metadata" : "examples");
      if (links.isPresent()) {
         document = saveSources(document, links.get());
      }
      Optional<List<WorkflowExample>> examples = examples(importer, document);
      if (examples.isPresent()) {
         document = saveExamples(document, examples.get(), sourceArtifact);
      }
      return document;
   }

   private static Optional<Map<String, ServiceRef>> metadataLinks(WorkflowRepositoryImporter importer)
         throws MockRepositoryImportException {
      try {
         return importer.getWorkflowMetadataLinks();
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   private Optional<List<WorkflowExample>> examples(WorkflowRepositoryImporter importer, WorkflowDocument document)
         throws MockRepositoryImportException {
      try {
         return importer.getWorkflowExamples(contentOf(document));
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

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

   public Optional<WorkflowDocument> getDocument(String documentId) {
      if (documentId.contains(":")) {
         String title = documentId.substring(0, documentId.lastIndexOf(':')).replace('+', ' ');
         String version = documentId.substring(documentId.lastIndexOf(':') + 1);
         return Optional.ofNullable(workflowDocumentRepository.findByTitleAndVersion(title, version));
      }
      return workflowDocumentRepository.findByIdOptional(documentId);
   }

   /**
    * Delete an imported workflow document and everything Microcks keeps for it, as the deletion of an API does: its raw
    * contract, its examples, its runs with the exchanges of their steps, its sessions with the calls they recorded and
    * the state they kept for the APIs. The runs still in progress report to a run that does not exist anymore.
    * @param documentId The id of the document
    * @return Whether the document existed; false when it is unknown, and nothing is deleted
    */
   public boolean deleteDocument(String documentId) {
      WorkflowDocument document = getDocument(documentId).orElse(null);
      if (document == null) {
         return false;
      }
      String id = document.getId();
      for (WorkflowSession session : workflowSessionRepository.list("documentId", id)) {
         workflowSessionRecordedCallRepository.delete("sessionId", session.getId());
         serviceStateRepository.deleteByKeyPrefix(WorkflowSessionStateKey.prefixOf(session.getId()));
      }
      workflowSessionRepository.delete("documentId", id);
      for (WorkflowResult run : workflowResultRepository.list("documentId", id)) {
         deleteExchanges(run);
      }
      workflowResultRepository.delete("documentId", id);
      workflowExampleRepository.delete("documentId", id);
      workflowResourceRepository.delete("documentId", id);
      workflowDocumentRepository.delete(document);
      log.info("Workflow document [{}] has been fully deleted", id);
      return true;
   }

   /** Delete the requests and responses the steps of a run exchanged. */
   private void deleteExchanges(WorkflowResult run) {
      List<WorkflowStepResult> steps = run.getSteps() == null ? List.of() : run.getSteps();
      for (WorkflowStepResult step : steps) {
         if (step.testCaseId() != null) {
            requestRepository.delete("testCaseId", step.testCaseId());
            responseRepository.delete("testCaseId", step.testCaseId());
         }
      }
   }

   public String contentOf(WorkflowDocument document) {
      WorkflowResource resource = document.getId() == null ? null
            : workflowResourceRepository.findMainByDocumentId(document.getId());
      return resource == null ? null : resource.getContent();
   }

   /** A workflow of an imported document, read from its stored workflow artifact content. */
   public Optional<ArazzoWorkflow> workflowOf(WorkflowDocument document, String workflowId) {
      String content = contentOf(document);
      if (content == null) {
         return Optional.empty();
      }
      try {
         return ArazzoWorkflowReader.workflow(ArazzoArtifactReader.parse(content), workflowId);
      } catch (ArazzoArtifactReadException are) {
         return Optional.empty();
      }
   }

   /** The recorded examples of one workflow of an imported document, in import order. */
   public List<WorkflowExample> getExamples(WorkflowDocument document, String workflowId) {
      return workflowExampleRepository.findByDocumentIdAndWorkflowId(document.getId(), workflowId);
   }

   public List<WorkflowSourceLink> getSourceLinks(String title, String version) {
      return resolveSources(workflowDocumentRepository.findByTitleAndVersion(title, version)).values().stream()
            .map(ResolvedSource::link).toList();
   }

   public List<WorkflowStatus> getWorkflowStatuses(String title, String version) {
      WorkflowDocument document = workflowDocumentRepository.findByTitleAndVersion(title, version);
      return statuses(document, contentOf(document), resolveSources(document));
   }

   public WorkflowDocument save(WorkflowDocument document, String content, String sourceArtifact)
         throws MockRepositoryImportException {
      for (int attempt = 1;; attempt++) {
         try {
            return saveOnce(document, content, sourceArtifact);
         } catch (RuntimeException re) {
            if (!DuplicateKeys.isDuplicateKey(re) || attempt == MAX_IMPORT_ATTEMPTS) {
               throw re;
            }
         }
      }
   }

   private WorkflowDocument saveOnce(WorkflowDocument document, String content, String sourceArtifact)
         throws MockRepositoryImportException {
      WorkflowDocument existing = workflowDocumentRepository.findByTitleAndVersion(document.getTitle(),
            document.getVersion());
      if (existing != null) {
         document.setId(existing.getId());
         document.setSources(document.sourcesLinkedTo(existing.links()));
      }
      document.setSourceArtifact(sourceArtifact);
      document.setImportDate(new Date());
      workflowDocumentRepository.persistOrUpdate(document);

      WorkflowRepositoryImporter importer = repositoryWorkflowImporter(content);
      List<WorkflowResource> resources;
      try {
         resources = importer.getWorkflowResourceDefinitions(document);
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
      workflowResourceRepository.delete("{ 'documentId': ?1, 'mainArtifact': true }", document.getId());
      for (WorkflowResource resource : resources) {
         resource.setDocumentId(document.getId());
         resource.setSourceArtifact(sourceArtifact);
         resource.setMainArtifact(true);
      }
      workflowResourceRepository.persistOrUpdate(resources);
      return document;
   }

   public WorkflowDocument saveSources(WorkflowDocument document, Map<String, ServiceRef> links) {
      document.setSources(document.sourcesLinkedTo(links));
      workflowDocumentRepository.persistOrUpdate(document);
      return document;
   }

   private static boolean mapsToApi(Map<String, ResolvedSource> sources, String apiName) {
      return sources.values().stream().anyMatch(source -> apiName.equals(source.link().apiName()));
   }

   public WorkflowDocumentSummary summary(WorkflowDocument document) {
      return summary(document, resolveSources(document));
   }

   private WorkflowDocumentSummary summary(WorkflowDocument document, Map<String, ResolvedSource> sources) {
      List<WorkflowDocumentSummary.Source> sourceSummaries = sources.values().stream().map(ResolvedSource::summary)
            .toList();
      Map<String, String> descriptions = workflowDescriptions(contentOf(document));
      List<WorkflowDocumentSummary.Workflow> workflowSummaries = statuses(document, contentOf(document), sources)
            .stream().map(status -> {
               WorkflowRunSummary lastRun = workflowRunService.getLastRun(document.getId(), status.workflowId());
               return new WorkflowDocumentSummary.Workflow(status, descriptions.get(status.workflowId()),
                     document.calls(status.workflowId()).size(), WorkflowRunService.lastResult(lastRun), lastRun);
            }).toList();
      return new WorkflowDocumentSummary(document.getId(), document.getTitle(), document.getVersion(),
            document.getFormat(), document.getFormatVersion(), document.getSourceArtifact(), document.getImportDate(),
            sourceSummaries, workflowSummaries);
   }

   private Map<String, String> workflowDescriptions(String content) {
      if (content == null) {
         return Map.of();
      }
      try {
         return workflowImporter(content).getWorkflowDescriptions();
      } catch (WorkflowImportException wie) {
         return Map.of();
      }
   }

   private static List<WorkflowStatus> statuses(WorkflowDocument document, String content,
         Map<String, ResolvedSource> sources) {
      return document.workflowIds().stream()
            .map(workflowId -> withAsyncSteps(status(workflowId, document.calls(workflowId), sources),
                  asyncStepIds(content, workflowId)))
            .toList();
   }

   private static List<String> asyncStepIds(String content, String workflowId) {
      if (content == null) {
         return List.of();
      }
      try {
         return workflowImporter(content).getAsyncStepIds(workflowId);
      } catch (WorkflowImportException wie) {
         return List.of();
      }
   }

   /** The ids of the asynchronous steps of an Arazzo workflow. */
   public static List<String> asyncStepIds(ArazzoWorkflow workflow) {
      return workflow.steps().stream().filter(step -> step.messaging() != null).map(ArazzoStep::stepId).toList();
   }

   public static String asyncStepsReason(List<String> asyncStepIds) {
      return "Async steps cannot be run yet: " + String.join(", ", asyncStepIds);
   }

   public static WorkflowStatus withAsyncSteps(WorkflowStatus status, List<String> asyncStepIds) {
      if (asyncStepIds.isEmpty()) {
         return status;
      }
      List<String> reasons = new ArrayList<>(status.reasons());
      reasons.add(asyncStepsReason(asyncStepIds));
      return new WorkflowStatus(status.workflowId(), false, reasons);
   }

   public static WorkflowStatus status(String workflowId, List<WorkflowStepOperation> calls,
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

   public static WorkflowStepOperation operationOf(WorkflowStepOperation call, Map<String, ResolvedSource> sources) {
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

   private static WorkflowStepOperation channelOf(WorkflowStepOperation call, ResolvedSource source) {
      String address = source.channels().get(call.channel());
      if (address == null) {
         return notFound(call, "Channel " + call.channel() + " not found in " + source.link().apiName() + " "
               + source.link().apiVersion());
      }
      return new WorkflowStepOperation(call.sourceName(), null, null, null, null, address);
   }

   public static String unlinkedReason(WorkflowSourceLink link) {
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

   /** The operation or channel a step declares before it is resolved against linked API contracts. */
   public static WorkflowStepOperation declaredOf(ArazzoOperationCall call) {
      return WorkflowStepOperation.declared(call.sourceName(), call.operationId(), call.channel());
   }

   /**
    * The main OpenAPI or Swagger contract Microcks stored for the API a source is linked to; null when none. The calls
    * a session verifies are checked against it too.
    */
   public String openApiContractOf(ResolvedSource source) {
      return resourceRepository.findMainByServiceId(source.serviceId()).stream().filter(
            resource -> resource.getType() == ResourceType.OPEN_API_SPEC || resource.getType() == ResourceType.SWAGGER)
            .map(Resource::getContent).findFirst().orElse(null);
   }

   public Map<String, ResolvedSource> resolveSources(WorkflowDocument document) {
      return resolveSources(document.sourceNames(), document.links());
   }

   public Map<String, ResolvedSource> resolveSources(List<String> sourceNames, Map<String, ServiceRef> links) {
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

   private static Map<String, String> asyncApiChannels(JsonNode contract) {
      Map<String, String> channels = new HashMap<>();
      for (Map.Entry<String, JsonNode> channel : contract.path("channels").properties()) {
         JsonNode address = channel.getValue().path("address");
         channels.put(channel.getKey(), address.isTextual() ? address.asText() : channel.getKey());
      }
      return channels;
   }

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
         return MissingNode.getInstance();
      }
   }

   public record ResolvedSource(WorkflowSourceLink link, Service api, Map<String, WorkflowStepOperation> operations,
         Map<String, String> channels) {

      public String serviceId() {
         return api == null ? null : api.getId();
      }

      WorkflowDocumentSummary.Source summary() {
         return api == null ? new WorkflowDocumentSummary.Source(link, null, null)
               : new WorkflowDocumentSummary.Source(link, api.getId(), api.getType());
      }
   }

   private record Candidate(WorkflowDocument document, String content, Map<String, String> declaredUrls) {
   }

   private Candidate read(String content) throws MockRepositoryImportException {
      JsonNode parsed = parse(content);
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         throw new MockRepositoryImportException(NOT_AN_ARAZZO_DOCUMENT);
      }
      WorkflowRepositoryImporter importer = repositoryWorkflowImporter(content);
      try {
         WorkflowDocument document = importer.getWorkflowDocument()
               .orElseThrow(() -> new WorkflowImportException(NOT_AN_ARAZZO_DOCUMENT));
         return new Candidate(document, content, importer.getSourceDescriptionUrls());
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   private Map<String, String> sourceDescriptionUrls(String content) throws MockRepositoryImportException {
      WorkflowRepositoryImporter importer = repositoryWorkflowImporter(content);
      try {
         return importer.getSourceDescriptionUrls();
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   private WorkflowImportAnalysis analyse(Candidate candidate, Map<String, WorkflowImportAnalysis.Match> matches,
         Map<String, ServiceRef> links) {
      WorkflowDocument document = candidate.document();
      Map<String, ResolvedSource> sources = resolveSources(document.sourceNames(), links);
      List<WorkflowStepOperation> calls = document.getWorkflows().stream()
            .flatMap(workflow -> workflow.steps().stream().map(WorkflowStep::operation)).toList();
      List<WorkflowImportAnalysis.Source> sourceAnalyses = document.sourceNames().stream()
            .map(sourceName -> analyse(sources.get(sourceName), candidate.declaredUrls().get(sourceName),
                  matches.get(sourceName), calls, sources))
            .toList();
      List<WorkflowImportAnalysis.WorkflowCheck> checks = document.workflowIds().stream()
            .map(workflowId -> check(workflowId, document.calls(workflowId), sources)).toList();
      return new WorkflowImportAnalysis(null, document.getFormat(), document.getFormatVersion(), document.getTitle(),
            document.getVersion(), document.workflowIds(), sourceAnalyses, checks, apis(),
            warnings(candidate.content()));
   }

   private List<String> warnings(String content) {
      try {
         return workflowImporter(content).getWarnings();
      } catch (WorkflowImportException wie) {
         return List.of();
      }
   }

   private List<ServiceRef> apis() {
      return serviceRepository.listAll(Sort.by("name", "version")).stream()
            .map(api -> new ServiceRef(api.getId(), api.getName(), api.getVersion())).toList();
   }

   private static Map<String, ServiceRef> storedLinks(WorkflowDocument document) {
      return document.links();
   }

   private static Map<String, ServiceRef> linkedSources(WorkflowDocument document, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      Map<String, ServiceRef> linkedSources = new HashMap<>();
      for (Map.Entry<String, ServiceRef> link : links.entrySet()) {
         if (!document.getSources().containsKey(link.getKey())) {
            throw new MockRepositoryImportException("Unknown source description: " + link.getKey());
         }
         if (link.getValue() != null) {
            linkedSources.put(link.getKey(), link.getValue());
         }
      }
      return linkedSources;
   }

   private static Map<String, ServiceRef> matchedLinks(Map<String, WorkflowImportAnalysis.Match> matches) {
      Map<String, ServiceRef> links = new HashMap<>();
      matches.forEach((sourceName, match) -> {
         if (match.status() == WorkflowImportAnalysis.Match.Status.MATCHED) {
            links.put(sourceName, new ServiceRef(null, match.contractTitle(), match.contractVersion()));
         }
      });
      return links;
   }

   private static Map<String, ServiceRef> expectedLinks(Map<String, WorkflowImportAnalysis.Match> matches) {
      Map<String, ServiceRef> links = new HashMap<>();
      matches.forEach((sourceName, match) -> {
         if (match.status() != WorkflowImportAnalysis.Match.Status.UNREADABLE) {
            links.put(sourceName, new ServiceRef(null, match.contractTitle(), match.contractVersion()));
         }
      });
      return links;
   }

   private Map<String, WorkflowImportAnalysis.Match> matchesOf(Candidate candidate) {
      Map<String, WorkflowImportAnalysis.Match> matches = new LinkedHashMap<>();
      candidate.declaredUrls().forEach((sourceName, url) -> matches.put(sourceName, workflowSourceMatcher.match(url)));
      return matches;
   }

   private static WorkflowImportAnalysis.Source analyse(ResolvedSource source, String declaredUrl,
         WorkflowImportAnalysis.Match match, List<WorkflowStepOperation> calls, Map<String, ResolvedSource> sources) {
      String sourceName = source.link().sourceName();
      Set<String> operations = new LinkedHashSet<>();
      Set<String> foundOperations = new LinkedHashSet<>();
      int unresolvedSteps = 0;
      for (WorkflowStepOperation call : calls) {
         if (call.sourceName().equals(sourceName)) {
            String called = call.channel() == null ? call.operationId() : "#/channels/" + call.channel();
            operations.add(called);
            if (operationOf(call, sources).reason() == null) {
               foundOperations.add(called);
            } else {
               unresolvedSteps++;
            }
         }
      }
      return new WorkflowImportAnalysis.Source(sourceName, declaredUrl, match, source.link(), operations.size(),
            foundOperations.size(), unresolvedSteps);
   }

   private static WorkflowImportAnalysis.WorkflowCheck check(String workflowId, List<WorkflowStepOperation> calls,
         Map<String, ResolvedSource> sources) {
      Set<String> apiNames = new LinkedHashSet<>();
      Set<String> unlinkedSources = new LinkedHashSet<>();
      Set<String> reasons = new LinkedHashSet<>();
      for (WorkflowStepOperation call : calls) {
         ResolvedSource source = sources.get(call.sourceName());
         if (unlinkedReason(source.link()) != null) {
            unlinkedSources.add(call.sourceName());
         } else {
            apiNames.add(source.link().apiName());
            String reason = operationOf(call, sources).reason();
            if (reason != null) {
               reasons.add(reason);
            }
         }
      }
      return new WorkflowImportAnalysis.WorkflowCheck(workflowId, unlinkedSources.isEmpty() && reasons.isEmpty(),
            List.copyOf(apiNames), List.copyOf(unlinkedSources), List.copyOf(reasons));
   }

   /** Parse Arazzo content as YAML or JSON. */
   public static JsonNode parse(String content) throws MockRepositoryImportException {
      try {
         return ArazzoArtifactReader.parse(content);
      } catch (ArazzoArtifactReadException are) {
         throw new MockRepositoryImportException("Arazzo document cannot be parsed as YAML or JSON", are);
      }
   }

   private Optional<WorkflowRepositoryImporter> detectWorkflowImporter(String content)
         throws MockRepositoryImportException {
      try {
         return Optional.of(workflowImporter(content));
      } catch (WorkflowImportException wie) {
         if (content != null && DECLARES_ARAZZO.matcher(content).lookingAt()) {
            throw new MockRepositoryImportException(wie.getMessage(), wie);
         }
         return Optional.empty();
      }
   }

   private static WorkflowRepositoryImporter workflowImporter(String content) throws WorkflowImportException {
      return WorkflowRepositoryImporterFactory.getWorkflowRepositoryImporter(content);
   }

   private static WorkflowRepositoryImporter repositoryWorkflowImporter(String content)
         throws MockRepositoryImportException {
      try {
         return workflowImporter(content);
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   private static WorkflowArtifactIdentity identity(WorkflowRepositoryImporter importer)
         throws MockRepositoryImportException {
      try {
         return importer.getWorkflowArtifactIdentity()
               .orElseThrow(() -> new MockRepositoryImportException("Workflow overlay identity is missing"));
      } catch (WorkflowImportException wie) {
         throw new MockRepositoryImportException(wie.getMessage(), wie);
      }
   }

   /** A file that cannot be read has no content: the importer reports why the content is invalid. */
   private static String contentOf(File file) {
      try {
         return Files.readString(file.toPath(), StandardCharsets.UTF_8);
      } catch (IOException ioe) {
         return "";
      }
   }
}
