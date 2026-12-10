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

import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowSession;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepResult;
import io.microcks.repository.RequestRepository;
import io.microcks.repository.ResponseRepository;
import io.microcks.repository.ServiceStateRepository;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowExampleRepository;
import io.microcks.repository.workflow.WorkflowResourceRepository;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.repository.workflow.WorkflowSessionRecordedCallRepository;
import io.microcks.repository.workflow.WorkflowSessionRepository;
import io.microcks.service.arazzo.ArazzoDocumentService;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Deletes an imported workflow document with everything Microcks keeps for it, as the deletion of an API does: its raw
 * contract, its examples, its runs with the exchanges of their steps, its sessions with the calls they recorded and the
 * state they kept for the APIs.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowDocumentDeletionService {

   private static final Logger log = LoggerFactory.getLogger(WorkflowDocumentDeletionService.class);

   private final ArazzoDocumentService arazzoDocumentService;
   private final WorkflowDocumentRepository workflowDocumentRepository;
   private final WorkflowResourceRepository workflowResourceRepository;
   private final WorkflowExampleRepository workflowExampleRepository;
   private final WorkflowResultRepository workflowResultRepository;
   private final WorkflowSessionRepository workflowSessionRepository;
   private final WorkflowSessionRecordedCallRepository workflowSessionRecordedCallRepository;
   private final RequestRepository requestRepository;
   private final ResponseRepository responseRepository;
   private final ServiceStateRepository serviceStateRepository;

   /**
    * Build a new WorkflowDocumentDeletionService with its required dependencies.
    * @param arazzoDocumentService                 To find the document, by its id
    * @param workflowDocumentRepository            The repository of imported workflow document
    * @param workflowResourceRepository            The repository of their raw documents
    * @param workflowExampleRepository             The repository of the examples of their workflows
    * @param workflowResultRepository              The repository of their runs
    * @param workflowSessionRepository             The repository of their sessions
    * @param workflowSessionRecordedCallRepository The repository of the calls their sessions recorded
    * @param requestRepository                     The repository of the requests the steps of the runs exchanged
    * @param responseRepository                    The repository of the responses the steps of the runs exchanged
    * @param serviceStateRepository                The repository of the state their sessions kept for the APIs
    */
   @Inject
   public WorkflowDocumentDeletionService(ArazzoDocumentService arazzoDocumentService,
         WorkflowDocumentRepository workflowDocumentRepository, WorkflowResourceRepository workflowResourceRepository,
         WorkflowExampleRepository workflowExampleRepository, WorkflowResultRepository workflowResultRepository,
         WorkflowSessionRepository workflowSessionRepository,
         WorkflowSessionRecordedCallRepository workflowSessionRecordedCallRepository,
         RequestRepository requestRepository, ResponseRepository responseRepository,
         ServiceStateRepository serviceStateRepository) {
      this.arazzoDocumentService = arazzoDocumentService;
      this.workflowDocumentRepository = workflowDocumentRepository;
      this.workflowResourceRepository = workflowResourceRepository;
      this.workflowExampleRepository = workflowExampleRepository;
      this.workflowResultRepository = workflowResultRepository;
      this.workflowSessionRepository = workflowSessionRepository;
      this.workflowSessionRecordedCallRepository = workflowSessionRecordedCallRepository;
      this.requestRepository = requestRepository;
      this.responseRepository = responseRepository;
      this.serviceStateRepository = serviceStateRepository;
   }

   /**
    * Delete an imported workflow document and everything kept for it. The runs still in progress report to a run that
    * does not exist anymore.
    * @param documentId The id of the document
    * @return Whether the document existed; false when it is unknown, and nothing is deleted
    */
   public boolean deleteDocument(String documentId) {
      WorkflowDocument document = arazzoDocumentService.getDocument(documentId).orElse(null);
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
      log.info("Arazzo document [{}] has been fully deleted", id);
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
}
