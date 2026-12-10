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
import io.microcks.artifact.arazzo.ArazzoDocumentReader;
import io.microcks.artifact.arazzo.ArazzoStepOrder;
import io.microcks.artifact.arazzo.ArazzoWorkflowReader;
import io.microcks.domain.ServiceRef;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowModel.WorkflowDocumentRef;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStep;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepOperation;
import io.microcks.repository.ServiceRepository;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.service.arazzo.ArazzoDocumentService.ResolvedSource;
import io.microcks.service.workflow.WorkflowSourceMatcher;
import io.microcks.service.workflow.view.WorkflowDocumentSummary;
import io.microcks.service.workflow.view.WorkflowImportAnalysis;
import io.microcks.service.workflow.view.WorkflowSourceLink;
import io.microcks.util.ReferenceResolver;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import com.fasterxml.jackson.databind.JsonNode;

import io.quarkus.panache.common.Sort;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Service bean behind the import dialog of Arazzo documents: it analyses a document and the links of its source
 * descriptions before the import, then imports both at once.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class ArazzoImportService {

   private static final String NOT_AN_ARAZZO_DOCUMENT = "Not an Arazzo document: it declares no arazzo version";

   private final ArazzoDocumentService arazzoDocumentService;
   private final WorkflowSourceMatcher workflowSourceMatcher;
   private final ServiceRepository serviceRepository;
   private final WorkflowDocumentRepository workflowDocumentRepository;

   /**
    * Build a new ArazzoImportService with its required dependencies.
    * @param arazzoDocumentService      The service that imports Arazzo documents and resolves their source descriptions
    * @param workflowSourceMatcher      The matcher of a source description to the API of its declared contract
    * @param serviceRepository          The repository of the APIs a source can be linked to
    * @param workflowDocumentRepository The repository of the imported Arazzo documents
    */
   @Inject
   public ArazzoImportService(ArazzoDocumentService arazzoDocumentService, WorkflowSourceMatcher workflowSourceMatcher,
         ServiceRepository serviceRepository, WorkflowDocumentRepository workflowDocumentRepository) {
      this.arazzoDocumentService = arazzoDocumentService;
      this.workflowSourceMatcher = workflowSourceMatcher;
      this.serviceRepository = serviceRepository;
      this.workflowDocumentRepository = workflowDocumentRepository;
   }

   /**
    * Analyse an Arazzo document before importing it: whether it can be imported, the API each source description is
    * matched to, and whether each workflow is ready to run with the links of its sources. Nothing is stored.
    * @param content The document as dropped, in YAML or JSON
    * @param links   The API the developer linked each source description to, by name, a source absent or mapped to null
    *                being not linked; null to link each source to the API it is matched to
    * @return The analysis of the document
    */
   public WorkflowImportAnalysis analyseArazzoDocument(String content, Map<String, ServiceRef> links) {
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

   /**
    * Analyse the links of the source descriptions of an imported Arazzo document, to link them again. The contract of a
    * source is read at the url resolved when the document was imported from a repository, else at its declared url.
    * @param documentId The identifier of the imported document
    * @param links      The API the developer linked each source description to, by name; null for the links of its
    *                   ArazzoMetadata, a source it does not link being linked to the API it is matched to
    * @return The analysis of the document; null when no document has this identifier
    * @throws MockRepositoryImportException if the stored document cannot be read anymore
    */
   public WorkflowImportAnalysis analyseImportedDocument(String documentId, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      WorkflowDocument document = workflowDocumentRepository.findByIdOptional(documentId).orElse(null);
      if (document == null) {
         return null;
      }
      String content = arazzoDocumentService.contentOf(document);
      Candidate candidate = new Candidate(document, content,
            ArazzoDocumentReader.sourceDescriptionUrls(ArazzoDocumentService.parse(content)));
      Map<String, WorkflowImportAnalysis.Match> matches = new LinkedHashMap<>();
      // The url resolved when the document was imported from a repository, else the url the document declares.
      candidate.declaredUrls().forEach((sourceName, url) -> matches.put(sourceName,
            workflowSourceMatcher.match(document.urlOf(sourceName) == null ? url : document.urlOf(sourceName))));
      Map<String, ServiceRef> chosenLinks = links;
      if (chosenLinks == null) {
         chosenLinks = matchedLinks(matches);
         chosenLinks.putAll(storedLinks(document));
      }
      return analyse(candidate, matches, chosenLinks);
   }

   /**
    * Link the source descriptions of an imported Arazzo document again: the links replace those of the document,
    * nothing else being modified.
    * @param documentId The identifier of the imported document
    * @param links      The API the developer linked each source description to, by name, a source absent or mapped to
    *                   null being not linked
    * @return The summary of the document; null when no document has this identifier
    * @throws MockRepositoryImportException if one of the links is refused: nothing is stored then
    */
   public WorkflowDocumentSummary relinkSources(String documentId, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      WorkflowDocument document = workflowDocumentRepository.findByIdOptional(documentId).orElse(null);
      if (document == null) {
         return null;
      }
      return arazzoDocumentService.summary(arazzoDocumentService.saveSources(document, linkedSources(document, links)));
   }

   /**
    * Import an Arazzo document an import job downloaded from a repository, all or nothing. Its source descriptions are
    * matched to the APIs of Microcks, a relative url being read in the repository. When the document has no link yet,
    * the matched links are stored in it; existing links are never replaced.
    * @param content    The document as downloaded, in YAML or JSON
    * @param fileName   The name of the file the document was downloaded from
    * @param repository The repository the document was downloaded from
    * @return The imported document, with the sources it still has to link
    * @throws MockRepositoryImportException if the document is refused: nothing is stored then
    */
   public WorkflowDocumentRef importArazzoDocument(String content, String fileName, ReferenceResolver repository)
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
      WorkflowDocument imported = arazzoDocumentService.save(candidate.document(), content, fileName);
      Map<String, ServiceRef> expectedLinks = expectedLinks(matches);
      if (!expectedLinks.isEmpty() && storedLinks(imported).isEmpty()) {
         arazzoDocumentService.saveSources(imported, expectedLinks);
      }
      return documentRef(imported.getTitle(), imported.getVersion());
   }

   /**
    * Import an ArazzoMetadata an import job downloaded from a repository.
    * @param content The ArazzoMetadata as downloaded, in YAML or JSON
    * @return The document the ArazzoMetadata links the sources of, with the sources it still has to link
    * @throws MockRepositoryImportException if the ArazzoMetadata is refused: nothing is stored then
    */
   public WorkflowDocumentRef importArazzoMetadata(String content) throws MockRepositoryImportException {
      WorkflowDocument document = arazzoDocumentService.importArazzoMetadata(content);
      return documentRef(document.getTitle(), document.getVersion());
   }

   /**
    * Import an ArazzoExamples an import job downloaded from a repository.
    * @param content        The ArazzoExamples as downloaded, in YAML or JSON
    * @param sourceArtifact The name of the file the ArazzoExamples was downloaded from
    * @return The document the ArazzoExamples records examples of, with the sources it still has to link
    * @throws MockRepositoryImportException if the ArazzoExamples is refused, its document not being imported for
    *                                       instance: nothing is stored then
    */
   public WorkflowDocumentRef importArazzoExamples(String content, String sourceArtifact)
         throws MockRepositoryImportException {
      WorkflowDocument document = arazzoDocumentService.importArazzoExamples(content, sourceArtifact);
      return documentRef(document.getTitle(), document.getVersion());
   }

   /** The document with this title and version, with its sources linked to no API; no source when not imported. */
   private WorkflowDocumentRef documentRef(String title, String version) {
      WorkflowDocument document = workflowDocumentRepository.findByTitleAndVersion(title, version);
      if (document == null) {
         return new WorkflowDocumentRef(null, title, version, List.of());
      }
      List<String> unlinkedSources = arazzoDocumentService.getSourceLinks(title, version).stream()
            .filter(link -> !link.linked()).map(WorkflowSourceLink::sourceName).toList();
      return new WorkflowDocumentRef(document.getId(), title, version, unlinkedSources);
   }

   /** The sources of a document that are linked to an API. */
   private static Map<String, ServiceRef> storedLinks(WorkflowDocument document) {
      return document.links();
   }

   private List<ServiceRef> apis() {
      return serviceRepository.listAll(Sort.by("name", "version")).stream()
            .map(api -> new ServiceRef(api.getId(), api.getName(), api.getVersion())).toList();
   }

   private WorkflowImportAnalysis analyse(Candidate candidate, Map<String, WorkflowImportAnalysis.Match> matches,
         Map<String, ServiceRef> links) {
      WorkflowDocument document = candidate.document();
      Map<String, ResolvedSource> sources = arazzoDocumentService.resolveSources(document.sourceNames(), links);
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
            warnings(document, candidate.content()));
   }

   /**
    * Arazzo 1.1 (5.8.5.2) intends dependsOn to coordinate asynchronous steps and recommends the order of the list for
    * synchronous ones, without forbidding it: such a document is imported, with a warning per workflow.
    */
   private static List<String> warnings(WorkflowDocument document, String content) {
      JsonNode parsed;
      try {
         parsed = ArazzoDocumentService.parse(content);
      } catch (MockRepositoryImportException e) {
         // The document was read to build the candidate: its content parses.
         return List.of();
      }
      return document.workflowIds().stream()
            .map(workflowId -> ArazzoWorkflowReader.workflow(parsed, workflowId).map(workflow -> {
               List<String> stepIds = ArazzoStepOrder.dependsOnBetweenSynchronousSteps(workflow);
               return stepIds.isEmpty() ? null
                     : workflowId + ": " + String.join(", ", stepIds) + " declare" + (stepIds.size() == 1 ? "s" : "")
                           + " dependsOn between synchronous steps, while Arazzo"
                           + " 1.1 intends dependsOn to coordinate asynchronous steps";
            }).orElse(null)).filter(Objects::nonNull).toList();
   }

   /**
    * Import an Arazzo document with the links of its source descriptions, stored as its ArazzoMetadata that replaces an
    * existing one. Both are imported, or none.
    * @param content  The document as dropped, in YAML or JSON
    * @param fileName The name of the file the document was dropped from; null when it is not known
    * @param links    The API the developer linked each source description to, by name, a source absent or mapped to
    *                 null being not linked
    * @return The summary of the imported document
    * @throws MockRepositoryImportException if the document or one of its links is refused: nothing is stored then
    */
   public WorkflowDocumentSummary importArazzoDocument(String content, String fileName, Map<String, ServiceRef> links)
         throws MockRepositoryImportException {
      Candidate candidate = read(content);
      WorkflowDocument document = candidate.document();
      Map<String, ServiceRef> linkedSources = linkedSources(document, links);
      expectedLinks(matchesOf(candidate)).forEach(linkedSources::putIfAbsent);
      WorkflowDocument imported = arazzoDocumentService.save(document, content, fileName);
      return arazzoDocumentService.summary(arazzoDocumentService.saveSources(imported, linkedSources));
   }

   /** A document read without being stored, with the url each of its source descriptions declares. */
   private record Candidate(WorkflowDocument document, String content, Map<String, String> declaredUrls) {
   }

   private static Candidate read(String content) throws MockRepositoryImportException {
      JsonNode parsed = ArazzoDocumentService.parse(content);
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         throw new MockRepositoryImportException(NOT_AN_ARAZZO_DOCUMENT);
      }
      return new Candidate(ArazzoDocumentService.document(parsed), content,
            ArazzoDocumentReader.sourceDescriptionUrls(parsed));
   }

   /**
    * The links of the source descriptions of a document that link them to an API, all of them being checked first.
    * @throws MockRepositoryImportException if a link names a source the document does not describe
    */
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

   /** Each source matched to a Microcks API is linked to it. */
   /** The links of the sources whose contract names an API Microcks has: what the analysis shows as linked now. */
   private static Map<String, ServiceRef> matchedLinks(Map<String, WorkflowImportAnalysis.Match> matches) {
      Map<String, ServiceRef> links = new HashMap<>();
      matches.forEach((sourceName, match) -> {
         if (match.status() == WorkflowImportAnalysis.Match.Status.MATCHED) {
            links.put(sourceName, new ServiceRef(null, match.contractTitle(), match.contractVersion()));
         }
      });
      return links;
   }

   /**
    * The API each source is expected to link to, as its readable contract names it (title and version), whether
    * Microcks has that API yet or not: once the API is imported, the source is linked to it. A source whose contract
    * cannot be read expects no API: it is linked in the dialog or with an ArazzoMetadata. Never by file name.
    */
   private static Map<String, ServiceRef> expectedLinks(Map<String, WorkflowImportAnalysis.Match> matches) {
      Map<String, ServiceRef> links = new HashMap<>();
      matches.forEach((sourceName, match) -> {
         if (match.status() != WorkflowImportAnalysis.Match.Status.UNREADABLE) {
            links.put(sourceName, new ServiceRef(null, match.contractTitle(), match.contractVersion()));
         }
      });
      return links;
   }

   /** What the contract each source declares says of the API to link it to; a relative url cannot be read. */
   private Map<String, WorkflowImportAnalysis.Match> matchesOf(Candidate candidate) {
      Map<String, WorkflowImportAnalysis.Match> matches = new LinkedHashMap<>();
      candidate.declaredUrls().forEach((sourceName, url) -> matches.put(sourceName, workflowSourceMatcher.match(url)));
      return matches;
   }

   /**
    * Import an Arazzo document uploaded from a file. The sources whose contract can be read (an absolute url) expect
    * the API it names, so that importing that API links them; links stored before are never replaced.
    * @param content  The document as uploaded, in YAML or JSON
    * @param fileName The name of the file the document was uploaded from; null when it is not known
    * @return The imported document
    * @throws MockRepositoryImportException if the document is refused: nothing is stored then
    */
   public WorkflowDocument importUploadedArazzoDocument(String content, String fileName)
         throws MockRepositoryImportException {
      Map<String, ServiceRef> expectedLinks = expectedLinks(matchesOf(read(content)));
      WorkflowDocument imported = arazzoDocumentService.importArazzoDocument(content, fileName);
      if (!expectedLinks.isEmpty() && storedLinks(imported).isEmpty()) {
         return arazzoDocumentService.saveSources(imported, expectedLinks);
      }
      return imported;
   }

   /**
    * The distinct operations or channels the steps call on a source, how many of them the linked API defines, and how
    * many steps call an operation or a channel of this source that is not found.
    */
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
            if (ArazzoDocumentService.operationOf(call, sources).reason() == null) {
               foundOperations.add(called);
            } else {
               unresolvedSteps++;
            }
         }
      }
      return new WorkflowImportAnalysis.Source(sourceName, declaredUrl, match, source.link(), operations.size(),
            foundOperations.size(), unresolvedSteps);
   }

   /**
    * A workflow is ready to run when each of its steps calls an operation found in a linked API; else it waits for the
    * sources its steps call to be linked, or for the operations not found in the linked APIs.
    */
   private static WorkflowImportAnalysis.WorkflowCheck check(String workflowId, List<WorkflowStepOperation> calls,
         Map<String, ResolvedSource> sources) {
      Set<String> apiNames = new LinkedHashSet<>();
      Set<String> unlinkedSources = new LinkedHashSet<>();
      Set<String> reasons = new LinkedHashSet<>();
      for (WorkflowStepOperation call : calls) {
         ResolvedSource source = sources.get(call.sourceName());
         if (ArazzoDocumentService.unlinkedReason(source.link()) != null) {
            unlinkedSources.add(call.sourceName());
         } else {
            apiNames.add(source.link().apiName());
            String reason = ArazzoDocumentService.operationOf(call, sources).reason();
            if (reason != null) {
               reasons.add(reason);
            }
         }
      }
      return new WorkflowImportAnalysis.WorkflowCheck(workflowId, unlinkedSources.isEmpty() && reasons.isEmpty(),
            List.copyOf(apiNames), List.copyOf(unlinkedSources), List.copyOf(reasons));
   }
}
