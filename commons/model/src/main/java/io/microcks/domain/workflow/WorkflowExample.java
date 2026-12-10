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

import io.microcks.domain.workflow.WorkflowModel.WorkflowStepExpectation;

import io.quarkus.mongodb.panache.common.MongoEntity;
import org.bson.BsonType;
import org.bson.codecs.pojo.annotations.BsonId;
import org.bson.codecs.pojo.annotations.BsonRepresentation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A recorded example of a workflow, as an ArazzoExamples file gives it: the inputs to run the workflow with and what
 * the run is expected to show, as an API example records a request and its expected response. Like the examples of an
 * API, it is one document per example, tied to the file it comes from: importing that file again replaces the examples
 * of that file only.
 * @author SebastienDegodez
 */
@MongoEntity(collection = "workflowExample")
public class WorkflowExample {

   @BsonId
   @BsonRepresentation(BsonType.OBJECT_ID)
   private String id;
   private String documentId;
   private String workflowId;
   private String name;
   private Map<String, Object> inputs;
   private List<WorkflowStepExpectation> steps = new ArrayList<>();
   private String stopsAt;
   private Map<String, Object> outputs;
   private String sourceArtifact;

   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   /** The id of the document whose workflow the example plays. */
   public String getDocumentId() {
      return documentId;
   }

   public void setDocumentId(String documentId) {
      this.documentId = documentId;
   }

   /** The id of the workflow the example plays. */
   public String getWorkflowId() {
      return workflowId;
   }

   public void setWorkflowId(String workflowId) {
      this.workflowId = workflowId;
   }

   /** The name of the example in that workflow. */
   public String getName() {
      return name;
   }

   public void setName(String name) {
      this.name = name;
   }

   /** The inputs to run the workflow with, by name. */
   public Map<String, Object> getInputs() {
      return inputs;
   }

   public void setInputs(Map<String, Object> inputs) {
      this.inputs = inputs;
   }

   /** What each listed step is expected to show, in the order of the ArazzoExamples. */
   public List<WorkflowStepExpectation> getSteps() {
      return steps;
   }

   public void setSteps(List<WorkflowStepExpectation> steps) {
      this.steps = steps;
   }

   /** The step the workflow is expected to stop at; null when it is expected to run to its end. */
   public String getStopsAt() {
      return stopsAt;
   }

   public void setStopsAt(String stopsAt) {
      this.stopsAt = stopsAt;
   }

   /** The outputs the workflow is expected to produce, by name; only those listed are checked. */
   public Map<String, Object> getOutputs() {
      return outputs;
   }

   public void setOutputs(Map<String, Object> outputs) {
      this.outputs = outputs;
   }

   /** The name of the ArazzoExamples file the example comes from; null when it is not known. */
   public String getSourceArtifact() {
      return sourceArtifact;
   }

   public void setSourceArtifact(String sourceArtifact) {
      this.sourceArtifact = sourceArtifact;
   }
}
