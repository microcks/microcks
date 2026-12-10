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

import io.microcks.domain.ServiceRef;

import java.util.List;
import java.util.Map;

/**
 * The value types of the workflow model: what Microcks deduces from an imported workflow document, the recorded
 * examples of its workflows, and what the runs and the verification sessions of these workflows record. The entities
 * stored in their own collection stay in their own class.
 * @author SebastienDegodez
 */
public final class WorkflowModel {

   private WorkflowModel() {
   }

   // ---------------------------
   // Documents
   // ---------------------------

   /**
    * The format of a workflow document: the model of workflows does not assume a single one.
    */
   public enum WorkflowFormat {
      /** An OpenAPI Initiative Arazzo document. */
      ARAZZO
   }

   /**
    * A workflow of a document, as Microcks deduces it when the document is imported: its id and its steps in order.
    * @param workflowId The id of the workflow in its document
    * @param steps      The steps of the workflow, in the order of the document
    */
   public record WorkflowDefinition(String workflowId, List<WorkflowStep> steps) {
   }

   /**
    * A step of a workflow, as Microcks keeps it to function: its id, the operation it calls and what a session needs to
    * answer the call, expressions being kept as they were written.
    * @param stepId           The id of the step in its workflow
    * @param operation        The operation the step calls, as its document declares it
    * @param parameters       The parameters the step sends with its call
    * @param bodyReplacements The value, an expression or a literal, each place of the body of the request is replaced
    *                         with, by the place; empty when the step replaces nothing
    * @param outputs          The expression each output of the step is read with, by output name
    */
   public record WorkflowStep(String stepId, WorkflowStepOperation operation, List<WorkflowStepParameter> parameters,
         Map<String, String> bodyReplacements, Map<String, String> outputs) {

      /** A step that keeps what a session needs; nothing when it is not given. */
      public WorkflowStep {
         parameters = parameters == null ? List.of() : parameters;
         bodyReplacements = bodyReplacements == null ? Map.of() : bodyReplacements;
         outputs = outputs == null ? Map.of() : outputs;
      }
   }

   /**
    * The operation a workflow step calls: as the document declares it, as found in the contract of the linked Microcks
    * API, or as a run called it. For an AsyncAPI step, the channel it sends or receives on.
    * @param sourceName  The name of the source description the operation belongs to
    * @param operationId The id of the operation in that source description; null for a step on a channel
    * @param method      The HTTP method of the operation, or the action Microcks names an AsyncAPI operation with
    *                    (SEND, RECEIVE, PUBLISH or SUBSCRIBE); null when not resolved yet or not found, or for a step
    *                    on a channel
    * @param path        The path template of the operation, or what Microcks names an AsyncAPI operation with after its
    *                    action; null when not resolved yet or not found, or for a step on a channel
    * @param reason      Why the operation or the channel is not found; null when it is found or not resolved yet
    * @param channel     The address of the AsyncAPI channel the step sends or receives on, else the name the step gives
    *                    it; null for an HTTP operation
    */
   public record WorkflowStepOperation(String sourceName, String operationId, String method, String path, String reason,
         String channel) {

      /** The operation a run called, found by method and path. */
      public WorkflowStepOperation(String sourceName, String operationId, String method, String path) {
         this(sourceName, operationId, method, path, null, null);
      }

      /**
       * The operation as the document declares it, before it is looked up in the contract of the linked API.
       * @param sourceName  The name of the source description
       * @param operationId The id of the operation; null for a step on a channel
       * @param channel     The name of the channel; null for an HTTP operation
       * @return The declared operation
       */
      public static WorkflowStepOperation declared(String sourceName, String operationId, String channel) {
         return new WorkflowStepOperation(sourceName, operationId, null, null, null, channel);
      }
   }

   /**
    * A parameter a workflow step sends with its call.
    * @param name  The name of the parameter
    * @param in    Where the parameter goes in the call: path, query, header or cookie
    * @param value The value of the parameter, a literal or an expression the format evaluates, kept as it was written
    */
   public record WorkflowStepParameter(String name, String in, String value) {
   }

   /**
    * A source description of a workflow document, as Microcks deduced it when importing the document.
    * @param url     The url of the contract of the source, resolved against the repository the document was imported
    *                from when it was a relative one; null when the document was not imported from a repository, its
    *                declared url being read then
    * @param service The Microcks API the source is linked to; null when it is linked to none
    */
   public record WorkflowSource(String url, ServiceRef service) {
   }

   /**
    * The Arazzo document an import job imported, or whose ArazzoMetadata or ArazzoExamples it imported, as the
    * Importers page shows it.
    * @param documentId      The identifier of the document
    * @param title           The title of the document
    * @param version         The version of the document
    * @param unlinkedSources The source descriptions of the document linked to no API of Microcks after the import, in
    *                        the order of the document
    */
   public record WorkflowDocumentRef(String documentId, String title, String version, List<String> unlinkedSources) {
   }

   // ---------------------------
   // Examples
   // ---------------------------

   /**
    * What a recorded example expects of a step of its workflow.
    * @param stepId  The id of the step
    * @param status  The exact HTTP status code the step is expected to get; null when it is not checked
    * @param outputs The outputs the step is expected to produce, by name; only those listed are checked
    */
   public record WorkflowStepExpectation(String stepId, Integer status, Map<String, Object> outputs) {
   }

   /**
    * The recorded example a run plays: its name, what it expects, and, once the run ended, whether the run matches it.
    * @param name              The name of the example
    * @param outputs           The outputs the workflow is expected to produce, by name
    * @param steps             What each listed step is expected to show
    * @param stopsAt           The step the workflow is expected to stop at; null when it is expected to run to its end
    * @param verdict           Whether the run matches the example; null while the run is in progress
    * @param unmetExpectations Each expectation the run does not meet
    */
   public record WorkflowExampleCheck(String name, Map<String, Object> outputs, List<WorkflowStepExpectation> steps,
         String stopsAt, WorkflowExampleVerdict verdict, List<String> unmetExpectations) {
   }

   /**
    * Whether a run played its recorded example. This verdict stands apart from the result of the run, as an example may
    * expect the workflow to fail.
    */
   public enum WorkflowExampleVerdict {
      /** Every expectation of the example holds. */
      MATCHES,
      /** At least one expectation of the example does not hold. */
      DOES_NOT_MATCH
   }

   // ---------------------------
   // Runs
   // ---------------------------

   /**
    * Where a run of an Arazzo workflow stands.
    */
   public enum WorkflowRunStatus {
      /** The minion is executing the run. */
      IN_PROGRESS,
      /** Every step passed. */
      SUCCESS,
      /** A step failed, or the run could not be executed. */
      FAILURE
   }

   /**
    * What the steps of a run call.
    */
   public enum WorkflowRunTarget {
      /** The Microcks mocks of the API linked to the source description of each step. */
      MOCKS,
      /** The implementations of the APIs, at the base URL set per source description for the run. */
      IMPLEMENTATIONS,
      /** The mocks of some source descriptions and the implementations of the others, as set for the run (S31). */
      MIXED
   }

   /**
    * Where a run of a workflow was launched from, when it was not launched from the Microcks UI or API.
    */
   public enum WorkflowRunOrigin {
      /** An application posted the inputs of the workflow to its Mock URL, to get its outputs played on the mocks. */
      MOCK_URL,
      /**
       * Not a run: the verification of the calls an application made to the mocks in a session, against the steps of
       * the workflow.
       */
      SESSION
   }

   /**
    * Where a run calls the operations of a source description, and the Microcks API it is linked to, kept by reference
    * so that the run stays readable once the API is deleted.
    * @param sourceName The name of the source description
    * @param serviceId  The id of the linked API
    * @param apiName    The name of the linked API
    * @param apiVersion The version of the linked API
    * @param baseUrl    The base URL the operations are called at: relative to Microcks for its mocks
    */
   public record WorkflowSourceTarget(String sourceName, String serviceId, String apiName, String apiVersion,
         String baseUrl) {
   }

   /**
    * How a step of a run ended.
    */
   public enum WorkflowStepStatus {
      /** The step got a response meeting all its success criteria. */
      PASSED,
      /** The step got no response, or one that does not meet a success criterion. */
      FAILED,
      /** The step was not executed, because an earlier step failed. */
      NOT_RUN
   }

   /**
    * A step of a run. Its index is its place in the execution order of the run, given by the minion when it starts the
    * step: a step called twice has two indexes, a step not run after a failure keeps its own.
    * @param index         The place of the step in the execution order, from 0
    * @param stepId        The id of the step in the workflow
    * @param operation     The operation the step called
    * @param status        How the step ended
    * @param statusCode    The status code of its response; null when it got none
    * @param elapsedTime   How long the step took, in milliseconds
    * @param criteria      Its success criteria, as evaluated
    * @param outputs       Its outputs, by name
    * @param testCaseId    The id the request and response of the step are stored under; null when it sent none
    * @param message       Why the step failed when no criterion tells it; null otherwise
    * @param requestUrl    The URL the step sent its request to; null when it sent none
    * @param parameters    The parameters it sent, resolved, with the runtime expression each came from
    * @param outputOrigins The runtime expression each of its outputs came from, by output name
    */
   public record WorkflowStepResult(int index, String stepId, WorkflowStepOperation operation,
         WorkflowStepStatus status, Integer statusCode, long elapsedTime, List<WorkflowCriterionResult> criteria,
         Map<String, Object> outputs, String testCaseId, String message, String requestUrl,
         List<WorkflowParameterValue> parameters, Map<String, String> outputOrigins) {
   }

   /**
    * A success criterion of a step, as evaluated on its response.
    * @param condition The condition of the criterion
    * @param values    The values of its runtime expressions, in the order of the condition
    * @param held      Whether the criterion held
    */
   public record WorkflowCriterionResult(String condition, List<WorkflowExpressionValue> values, boolean held) {
   }

   /**
    * The value a runtime expression had when a criterion was evaluated.
    * @param expression The runtime expression, such as $statusCode
    * @param value      Its value
    */
   public record WorkflowExpressionValue(String expression, Object value) {
   }

   /**
    * A parameter a step of a run sent, with the value it resolved to and where that value came from.
    * @param name       The name of the parameter
    * @param in         Where it was sent: path, query or header
    * @param value      The value it was sent with
    * @param expression The runtime expression the value came from, such as $steps.list.outputs.first; null for a
    *                   constant
    */
   public record WorkflowParameterValue(String name, String in, Object value, String expression) {
   }

   /**
    * The example the Microcks mocks lack for a run against them to go on: the step that failed sent values for which
    * the operation it called has no example.
    * @param stepIndex     The index of the step that failed, in the execution order of the run
    * @param stepId        The id of that step in the workflow
    * @param serviceId     The id of the Microcks API whose mocks the step called
    * @param operationId   The operationId of the operation the step called, such as GetPastryByName
    * @param operationName The name of that operation in Microcks, such as GET /pastry/{name}
    * @param parameters    The parameters the mocks dispatch on, as the step sent them, with no example for these values
    */
   public record WorkflowMissingExample(int stepIndex, String stepId, String serviceId, String operationId,
         String operationName, List<WorkflowParameterValue> parameters) {
   }

   // ---------------------------
   // Verification sessions
   // ---------------------------

   /**
    * A step of a workflow set to fail in a verification session: in that session, the mocks answer the operation of the
    * step with one of its existing examples instead of dispatching the call.
    * @param stepId        The step set to fail
    * @param apiName       The name of the Microcks API the source of the step is linked to
    * @param apiVersion    The version of that API
    * @param operationName The operation of the step, as Microcks names it in that API
    * @param exampleName   The name of the example of that operation the mocks answer with
    */
   public record WorkflowInjectedFailure(String stepId, String apiName, String apiVersion, String operationName,
         String exampleName) {
   }

   /**
    * The verification session a workflow result verifies: the calls an application made to the mocks in that session.
    * @param sessionId The id of the session
    * @param calls     The calls the session received, in their order of receipt, each with the step it was matched to
    */
   public record WorkflowSessionCheck(String sessionId, List<WorkflowSessionCall> calls) {
   }

   /**
    * A call the mocks received in a verification session, and the step of the workflow it was matched to.
    * @param index      The place of the call in the order the session received its calls, from 0
    * @param apiName    The name of the Microcks API whose mocks received the call
    * @param apiVersion The version of that API
    * @param method     The method of the call
    * @param path       The path the call was sent to, after the name and version of the API
    * @param stepId     The step of the workflow the call was matched to; null when it matches none
    * @param failure    Why the call fails the verification, such as a call no remaining step of the workflow expects;
    *                   null when it does not
    */
   public record WorkflowSessionCall(long index, String apiName, String apiVersion, String method, String path,
         String stepId, String failure) {

      /** A call that does not fail the verification. */
      public WorkflowSessionCall(long index, String apiName, String apiVersion, String method, String path,
            String stepId) {
         this(index, apiName, apiVersion, method, path, stepId, null);
      }
   }
}
