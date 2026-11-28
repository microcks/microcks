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

import io.microcks.domain.workflow.WorkflowResource;
import io.microcks.repository.ObjectIdRepository;

import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.bson.Document;

/**
 * Repository for the raw artifacts of the workflow documents.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowResourceRepository implements ObjectIdRepository<WorkflowResource> {

   /**
    * Panache has no declarative index support: create the indexes (idempotent) at startup. A document has one main
    * artifact, whatever the imports of it at the same time.
    */
   void ensureIndexes(@Observes StartupEvent event) {
      mongoCollection().createIndex(Indexes.ascending("documentId"));
      mongoCollection().createIndex(Indexes.ascending("documentId", "mainArtifact"), new IndexOptions().unique(true)
            .partialFilterExpression(new Document("mainArtifact", true)).name("documentId_mainArtifact_unique"));
   }

   /**
    * @param documentId The id of a workflow document
    * @return Its main artifact, as it was imported; null when it has none
    */
   public WorkflowResource findMainByDocumentId(String documentId) {
      return find(new Document("documentId", documentId).append("mainArtifact", true)).firstResult();
   }
}
