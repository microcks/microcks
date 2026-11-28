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
package io.microcks.repository.workflow;

import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.repository.ObjectIdRepository;

import com.mongodb.client.model.Indexes;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.bson.Document;

import java.util.List;

/**
 * Repository for the recorded examples of the workflows.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowExampleRepository implements ObjectIdRepository<WorkflowExample> {

   /** Panache has no declarative index support: create the index of the documents (idempotent) at startup. */
   void ensureIndexes(@Observes StartupEvent event) {
      mongoCollection().createIndex(Indexes.ascending("documentId"));
   }

   /**
    * @param documentId The id of a workflow document
    * @param workflowId The id of a workflow of that document
    * @return The examples of that workflow, in the order they were imported
    */
   public List<WorkflowExample> findByDocumentIdAndWorkflowId(String documentId, String workflowId) {
      return find(new Document("documentId", documentId).append("workflowId", workflowId), new Document("_id", 1))
            .list();
   }

   /**
    * Delete the examples a file gave to a document, before importing that file again.
    * @param documentId     The id of a workflow document
    * @param sourceArtifact The name of the file the examples come from; null for those imported without a file name
    * @return How many examples were deleted
    */
   public long deleteByDocumentIdAndSourceArtifact(String documentId, String sourceArtifact) {
      return delete(new Document("documentId", documentId).append("sourceArtifact", sourceArtifact));
   }
}
