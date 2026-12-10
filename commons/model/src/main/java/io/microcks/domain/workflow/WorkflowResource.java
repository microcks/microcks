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
package io.microcks.domain.workflow;

import io.microcks.domain.workflow.WorkflowModel.WorkflowFormat;

import io.quarkus.mongodb.panache.common.MongoEntity;
import org.bson.BsonType;
import org.bson.codecs.pojo.annotations.BsonId;
import org.bson.codecs.pojo.annotations.BsonRepresentation;

/**
 * The raw artifact of a workflow document, as it was imported: what a Resource is to a Service. The document keeps the
 * model Microcks deduces from it, this resource keeps the contract itself, read back when something needs it.
 * @author SebastienDegodez
 */
@MongoEntity(collection = "workflowResource")
public class WorkflowResource {

   @BsonId
   @BsonRepresentation(BsonType.OBJECT_ID)
   private String id;
   private String documentId;
   private String name;
   private WorkflowFormat format;
   private String content;
   private String sourceArtifact;
   private boolean mainArtifact = true;

   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   /** The id of the document this resource is the contract of. */
   public String getDocumentId() {
      return documentId;
   }

   public void setDocumentId(String documentId) {
      this.documentId = documentId;
   }

   public String getName() {
      return name;
   }

   public void setName(String name) {
      this.name = name;
   }

   /** The format of the contract, which tells how to read it. */
   public WorkflowFormat getFormat() {
      return format;
   }

   public void setFormat(WorkflowFormat format) {
      this.format = format;
   }

   /** The contract, as it was imported. */
   public String getContent() {
      return content;
   }

   public void setContent(String content) {
      this.content = content;
   }

   /** The name of the file the contract was imported from; null when it is not known. */
   public String getSourceArtifact() {
      return sourceArtifact;
   }

   public void setSourceArtifact(String sourceArtifact) {
      this.sourceArtifact = sourceArtifact;
   }

   /** Whether this is the main artifact of the document, as opposed to a secondary one. */
   public boolean isMainArtifact() {
      return mainArtifact;
   }

   public void setMainArtifact(boolean mainArtifact) {
      this.mainArtifact = mainArtifact;
   }
}
