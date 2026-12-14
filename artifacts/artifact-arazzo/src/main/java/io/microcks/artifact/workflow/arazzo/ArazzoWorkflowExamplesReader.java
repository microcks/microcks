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
package io.microcks.artifact.workflow.arazzo;

import io.microcks.artifact.arazzo.ArazzoDataFlow;
import io.microcks.artifact.arazzo.ArazzoStep;
import io.microcks.artifact.arazzo.ArazzoWorkflow;
import io.microcks.artifact.arazzo.ArazzoWorkflowReader;
import io.microcks.artifact.workflow.WorkflowImportException;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepExpectation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the workflows section of a WorkflowExamples.
 */
public final class ArazzoWorkflowExamplesReader {

   private static final String INVALID_EXAMPLES = "Invalid WorkflowExamples: ";
   private static final int LOWEST_STATUS = 100;
   private static final int HIGHEST_STATUS = 599;
   private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

   private ArazzoWorkflowExamplesReader() {
   }

   /**
    * Read each WorkflowExamples entry and validate it against the declared workflow in the imported workflow document.
    * @param examples The workflows section of a WorkflowExamples: examples by name, by workflow id
    * @param parsed   The imported workflow document, parsed
    * @return The examples, in the order of the WorkflowExamples, tied to no document yet
    * @throws WorkflowImportException if an example does not fit its workflow
    */
   public static List<WorkflowExample> read(JsonNode examples, JsonNode parsed) throws WorkflowImportException {
      List<WorkflowExample> read = new ArrayList<>();
      for (Map.Entry<String, JsonNode> workflowExamples : examples.properties()) {
         Optional<ArazzoWorkflow> workflow = ArazzoWorkflowReader.workflow(parsed, workflowExamples.getKey());
         for (Map.Entry<String, JsonNode> example : workflowExamples.getValue().properties()) {
            if (workflow.isEmpty()) {
               throw new WorkflowImportException(INVALID_EXAMPLES + "example " + example.getKey()
                     + " names the unknown workflow " + workflowExamples.getKey());
            }
            read.add(example(workflow.get(), example.getKey(), example.getValue()));
         }
      }
      return read;
   }

   private static WorkflowExample example(ArazzoWorkflow workflow, String name, JsonNode example)
         throws WorkflowImportException {
      String refusal = INVALID_EXAMPLES + "example " + name + " of " + workflow.workflowId() + " ";
      Set<String> inputNames = new LinkedHashSet<>(ArazzoDataFlow.inputUses(workflow).keySet());
      inputNames.addAll(ArazzoDataFlow.neededInputs(workflow));
      Map<String, Object> inputs = values(example.path("inputs"), inputNames, refusal + "gives the unknown input ", "");
      Map<String, Object> outputs = values(example.path("outputs"), workflow.outputs().keySet(),
            refusal + "expects the unknown output ", "");
      Map<String, ArazzoStep> steps = new LinkedHashMap<>();
      workflow.steps().forEach(step -> steps.put(step.stepId(), step));
      List<WorkflowStepExpectation> expectations = new ArrayList<>();
      for (Map.Entry<String, JsonNode> expectation : example.path("steps").properties()) {
         ArazzoStep step = steps.get(expectation.getKey());
         if (step == null) {
            throw new WorkflowImportException(refusal + "expects the unknown step " + expectation.getKey());
         }
         expectations.add(new WorkflowStepExpectation(step.stepId(),
               status(expectation.getValue().path("status"), refusal, step.stepId()),
               values(expectation.getValue().path("outputs"), step.outputs().keySet(),
                     refusal + "expects the unknown output ", " of step " + step.stepId())));
      }
      String stopsAt = example.path("stopsAt").isMissingNode() ? null : example.path("stopsAt").asText();
      if (stopsAt != null && !steps.containsKey(stopsAt)) {
         throw new WorkflowImportException(refusal + "stops at the unknown step " + stopsAt);
      }
      WorkflowExample recorded = new WorkflowExample();
      recorded.setWorkflowId(workflow.workflowId());
      recorded.setName(name);
      recorded.setInputs(inputs);
      recorded.setOutputs(outputs);
      recorded.setSteps(expectations);
      recorded.setStopsAt(stopsAt);
      return recorded;
   }

   private static Map<String, Object> values(JsonNode values, Set<String> knownNames, String unknownPrefix,
         String unknownSuffix) throws WorkflowImportException {
      Map<String, Object> read = new LinkedHashMap<>();
      for (Map.Entry<String, JsonNode> value : values.properties()) {
         if (!knownNames.contains(value.getKey())) {
            throw new WorkflowImportException(unknownPrefix + value.getKey() + unknownSuffix);
         }
         read.put(value.getKey(), YAML.convertValue(value.getValue(), Object.class));
      }
      return read;
   }

   private static Integer status(JsonNode status, String refusal, String stepId) throws WorkflowImportException {
      if (status.isMissingNode()) {
         return null;
      }
      if (!status.isInt() || status.asInt() < LOWEST_STATUS || status.asInt() > HIGHEST_STATUS) {
         throw new WorkflowImportException(refusal + "expects status " + status.asText() + " at step " + stepId
               + ", not an exact HTTP status code");
      }
      return status.asInt();
   }
}
