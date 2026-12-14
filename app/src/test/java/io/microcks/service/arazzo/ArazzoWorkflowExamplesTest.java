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

import io.microcks.service.workflow.WorkflowDocumentService;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.service.workflow.view.WorkflowDetail;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepExpectation;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.ServiceRef;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowExampleRepository;
import io.microcks.artifact.MockRepositoryImportException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Acceptance tests of the recorded examples of the workflows of an Arazzo document, given by an WorkflowExamples: how
 * they are imported, offered to run, and kept when the sources are linked again.
 *
 * <pre>
 * Feature: Examples of the workflows of an Arazzo document
 *   Scenario: Examples of an imported document are stored apart from the links of its sources
 *   Scenario: Examples of a document that is not imported are refused
 *   Scenario: Re-importing the examples replaces those of the document
 *   Scenario: Linking the sources again leaves the examples as they are
 *   Scenario: An example removed from its file is gone when the file is imported again
 *   Scenario: Importing the file of a document again leaves the examples of its other files
 *   Scenario: Importing the document again keeps its examples
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
class ArazzoWorkflowExamplesTest {

   private static final String FIXTURES = "/io/microcks/service/arazzo/";
   private static final String EXAMPLES = "examples.arazzo-examples.yaml";

   @Inject
   private WorkflowDocumentService arazzoDocumentService;

   @Inject
   private ArazzoWorkflowService arazzoWorkflowService;

   @Inject
   private WorkflowDocumentRepository workflowDocumentRepository;

   @Inject
   private WorkflowExampleRepository workflowExampleRepository;

   @Test
   void theExamplesAreImportedForTheDocumentWithoutTouchingTheLinksOfItsSources() throws Exception {
      arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowMetadata(fixture("pastry.arazzo-metadata.yaml"));

      WorkflowDocument document = arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"));

      assertEquals(List.of(
            "readThenReprice/eclair-repriced inputs {newPrice=2.6, pastry=Eclair Cafe} outputs {after=2.6, before=2.5}",
            "readThenReprice/millefeuille-repriced inputs {newPrice=4.5, pastry=Millefeuille}",
            "listThenReadFirst/unknown-first-pastry steps [list 200 {first=Baba Rhum}, readFirst 404] stops at readFirst"),
            examplesOf(document));
      assertEquals(Map.of("pastryApi", "API Pastry - 2.0 2.0.0"),
            sourcesOf(workflowDocumentRepository.findByTitleAndVersion("API Pastry scenarios", "1.0.0")));
   }

   @Test
   void eachWorkflowOffersItsOwnExamplesToRun() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"));

      assertEquals(List.of("eclair-repriced", "millefeuille-repriced"), exampleNames(document, "readThenReprice"));
      assertEquals(List.of("unknown-first-pastry"), exampleNames(document, "listThenReadFirst"));
   }

   @Test
   void reImportingTheExamplesReplacesThoseOfTheDocument() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"));

      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "numbers"));

      assertEquals(List.of("tartelette-repriced"), exampleNames(document, "readThenReprice"));
      assertEquals(List.of(), exampleNames(document, "listThenReadFirst"));
      assertEquals(1, workflowExampleRepository.count());
   }

   @Test
   void anExampleRemovedFromItsFileIsGoneWhenTheFileIsImportedAgain() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"), "recorded.arazzo-examples.yaml");

      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded-without-millefeuille"),
            "recorded.arazzo-examples.yaml");

      assertEquals(List.of("eclair-repriced"), exampleNames(document, "readThenReprice"));
      assertEquals(List.of("unknown-first-pastry"), exampleNames(document, "listThenReadFirst"));
   }

   @Test
   void importingTheFileOfADocumentAgainLeavesTheExamplesOfItsOtherFiles() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"), "recorded.arazzo-examples.yaml");
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "numbers"), "numbers.arazzo-examples.yaml");

      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded-without-millefeuille"),
            "recorded.arazzo-examples.yaml");

      assertEquals(List.of("eclair-repriced", "tartelette-repriced"),
            exampleNames(document, "readThenReprice").stream().sorted().toList());
   }

   @Test
   void importingTheDocumentAgainKeepsItsExamples() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"));

      arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));

      assertEquals(List.of("eclair-repriced", "millefeuille-repriced"), exampleNames(document, "readThenReprice"));
      assertEquals(List.of("unknown-first-pastry"), exampleNames(document, "listThenReadFirst"));
   }

   @Test
   void anExpectedStatusIsAnyExactHttpStatusCode() throws Exception {
      arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));

      WorkflowDocument document = arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "status-bounds"));

      assertEquals(List.of("listThenReadFirst/unknown-first-pastry steps [list 100, readFirst 599]"),
            examplesOf(document));
   }

   /** Examples with one that does not fit its workflow, or for a document that is not imported, are refused whole. */
   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
         "unknown-workflow | Invalid WorkflowExamples: example eclair-read-twice names the unknown workflow readTwice",
         "unknown-input | Invalid WorkflowExamples: example eclair-repriced of readThenReprice gives the unknown input price",
         "unknown-output | Invalid WorkflowExamples: example eclair-repriced of readThenReprice expects the unknown output total",
         "unknown-step | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst expects the unknown step readSecond",
         "unknown-step-output | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst expects the unknown output last of step list",
         "unknown-stop | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst stops at the unknown step readSecond",
         "status-range | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst expects status 4XX at step readFirst, not an exact HTTP status code",
         "status-default | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst expects status default at step readFirst, not an exact HTTP status code",
         "status-below-range | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst expects status 99 at step readFirst, not an exact HTTP status code",
         "status-above-range | Invalid WorkflowExamples: example unknown-first-pastry of listThenReadFirst expects status 600 at step readFirst, not an exact HTTP status code",
         "no-document | Import the Arazzo document Unknown scenarios 1.0.0 before its examples" })
   void anExampleThatDoesNotFitItsWorkflowRefusesAllTheExamples(String example, String reason) throws Exception {
      arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      String content = exampleOf(EXAMPLES, example);

      MockRepositoryImportException refusal = assertThrows(MockRepositoryImportException.class,
            () -> arazzoDocumentService.importWorkflowExamples(content));

      assertEquals(reason, refusal.getMessage());
      assertEquals(0, workflowExampleRepository.count());
   }

   @Test
   void linkingTheSourcesAgainFromTheImportDialogKeepsTheExamples() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"));

      arazzoDocumentService.importDocument(fixture("pastry-scenarios.arazzo.yaml"), "pastry-scenarios.arazzo.yaml",
            Map.of("pastryApi", new ServiceRef(null, "API Pastry - 2.0", "2.0.0")));

      assertEquals(List.of("eclair-repriced", "millefeuille-repriced"), exampleNames(document, "readThenReprice"));
      assertEquals(List.of("unknown-first-pastry"), exampleNames(document, "listThenReadFirst"));
   }

   @Test
   void changingTheLinkOfTheSourcesKeepsTheExamples() throws Exception {
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(EXAMPLES, "recorded"));
      List<String> exampleIds = workflowExampleRepository.listAll().stream().map(WorkflowExample::getId).sorted()
            .toList();

      arazzoDocumentService.relinkSources(document.getId(),
            Map.of("pastryApi", new ServiceRef(null, "API Pastry - 2.0", "2.0.0")));

      assertEquals(List.of("eclair-repriced", "millefeuille-repriced"), exampleNames(document, "readThenReprice"));
      assertEquals(List.of("unknown-first-pastry"), exampleNames(document, "listThenReadFirst"));
      assertEquals(exampleIds,
            workflowExampleRepository.listAll().stream().map(WorkflowExample::getId).sorted().toList());
   }

   private List<String> exampleNames(WorkflowDocument document, String workflowId) {
      return arazzoWorkflowService.getWorkflowDetail(document.getId(), workflowId).orElseThrow().examples().stream()
            .map(WorkflowDetail.Example::name).toList();
   }

   /** The examples of a document, by workflow in the order of the document. */
   private List<String> examplesOf(WorkflowDocument document) {
      return document.workflowIds().stream()
            .flatMap(workflowId -> arazzoDocumentService.getExamples(document, workflowId).stream())
            .map(ArazzoWorkflowExamplesTest::describe).toList();
   }

   private static Map<String, String> sourcesOf(WorkflowDocument document) {
      return document.links().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
            source -> source.getValue().getName() + " " + source.getValue().getVersion()));
   }

   /** An example as its workflow, name, then what it gives and expects, each part only when the examples give it. */
   static String describe(WorkflowExample example) {
      StringBuilder description = new StringBuilder(example.getWorkflowId() + "/" + example.getName());
      if (!example.getInputs().isEmpty()) {
         description.append(" inputs ").append(sorted(example.getInputs()));
      }
      if (!example.getOutputs().isEmpty()) {
         description.append(" outputs ").append(sorted(example.getOutputs()));
      }
      if (!example.getSteps().isEmpty()) {
         description.append(" steps ")
               .append(example.getSteps().stream().map(ArazzoWorkflowExamplesTest::describe).toList());
      }
      if (example.getStopsAt() != null) {
         description.append(" stops at ").append(example.getStopsAt());
      }
      return description.toString();
   }

   private static String describe(WorkflowStepExpectation step) {
      return step.stepId() + (step.status() == null ? "" : " " + step.status())
            + (step.outputs().isEmpty() ? "" : " " + sorted(step.outputs()));
   }

   private static Map<String, Object> sorted(Map<String, Object> values) {
      return new TreeMap<>(values);
   }

   private static String fixture(String fileName) throws IOException {
      try (InputStream stream = ArazzoWorkflowExamplesTest.class.getResourceAsStream(FIXTURES + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   /**
    * @param fileName The fixture of a category, holding one YAML document per example, each announced by a
    *                 {@code # example: <name> - <what>} comment
    * @param example  The name of the example
    * @return The YAML document of that example
    */
   static String exampleOf(String fileName, String example) throws IOException {
      String marker = "# example: " + example + " ";
      return Arrays.stream(fixture(fileName).split("\n---\n")).filter(document -> document.contains(marker)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException(example + " is not in " + fileName));
   }
}
