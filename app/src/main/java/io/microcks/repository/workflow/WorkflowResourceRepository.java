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

import jakarta.enterprise.context.ApplicationScoped;
import org.bson.Document;

/**
 * Repository for the raw artifacts of the workflow documents.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowResourceRepository implements ObjectIdRepository<WorkflowResource> {

   /**
    * @param documentId The id of a workflow document
    * @return Its main artifact, as it was imported; null when it has none
    */
   public WorkflowResource findMainByDocumentId(String documentId) {
      return find(new Document("documentId", documentId).append("mainArtifact", true)).firstResult();
   }
}
