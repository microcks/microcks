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
import io.microcks.domain.workflow.WorkflowModel.WorkflowDefinition;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStep;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepOperation;
import io.microcks.domain.workflow.WorkflowModel.WorkflowSource;

import io.microcks.domain.ServiceRef;

import io.quarkus.mongodb.panache.common.MongoEntity;
import org.bson.BsonType;
import org.bson.codecs.pojo.annotations.BsonId;
import org.bson.codecs.pojo.annotations.BsonIgnore;
import org.bson.codecs.pojo.annotations.BsonRepresentation;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A workflow document imported into Microcks, identified by its title and version; its format tells how to read it.
 * Like a Service, it holds what Microcks deduces when the document is imported and needs to function: the workflows
 * with their steps and the operation each step calls, and the links of its source descriptions to Microcks APIs. The
 * raw contract is a {@link WorkflowResource}, the recorded examples are {@link WorkflowExample}s.
 * @author SebastienDegodez
 */
@MongoEntity(collection = "workflowDocument")
public class WorkflowDocument {

   @BsonId
   @BsonRepresentation(BsonType.OBJECT_ID)
   private String id;
   private String title;
   private String version;
   private WorkflowFormat format;
   private String formatVersion;
   private String sourceArtifact;
   private Date importDate;
   private List<WorkflowDefinition> workflows = List.of();
   private LinkedHashMap<String, WorkflowSource> sources = new LinkedHashMap<>();

   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   public String getTitle() {
      return title;
   }

   public void setTitle(String title) {
      this.title = title;
   }

   public String getVersion() {
      return version;
   }

   public void setVersion(String version) {
      this.version = version;
   }

   public WorkflowFormat getFormat() {
      return format;
   }

   public void setFormat(WorkflowFormat format) {
      this.format = format;
   }

   public String getFormatVersion() {
      return formatVersion;
   }

   public void setFormatVersion(String formatVersion) {
      this.formatVersion = formatVersion;
   }

   /** The name of the file the document was imported from; null when it is not known. */
   public String getSourceArtifact() {
      return sourceArtifact;
   }

   public void setSourceArtifact(String sourceArtifact) {
      this.sourceArtifact = sourceArtifact;
   }

   public Date getImportDate() {
      return importDate;
   }

   public void setImportDate(Date importDate) {
      this.importDate = importDate;
   }

   /** The workflows of the document, in its order, each with its steps and the operation each step calls. */
   public List<WorkflowDefinition> getWorkflows() {
      return workflows;
   }

   public void setWorkflows(List<WorkflowDefinition> workflows) {
      this.workflows = workflows;
   }

   /**
    * The source descriptions of the document, in its order, each with the Microcks API it is linked to; a source linked
    * to no API is kept with a null link, so that the names of the sources do not have to be read in the contract again.
    */
   public LinkedHashMap<String, WorkflowSource> getSources() {
      return sources;
   }

   public void setSources(LinkedHashMap<String, WorkflowSource> sources) {
      this.sources = sources;
   }

   /** @return The ids of the workflows of the document, in its order */
   @BsonIgnore
   public List<String> workflowIds() {
      return workflows.stream().map(WorkflowDefinition::workflowId).toList();
   }

   /**
    * @param workflowId The id of a workflow
    * @return The workflow, empty if the document has none with this id
    */
   public Optional<WorkflowDefinition> workflow(String workflowId) {
      return workflows.stream().filter(workflow -> workflow.workflowId().equals(workflowId)).findFirst();
   }

   /**
    * @param workflowId The id of a workflow of the document
    * @return The operation each of its steps calls, in the order of the steps; none when the document has no such
    *         workflow
    */
   public List<WorkflowStepOperation> calls(String workflowId) {
      return workflow(workflowId).map(workflow -> workflow.steps().stream().map(WorkflowStep::operation).toList())
            .orElse(List.of());
   }

   /** @return The names of the source descriptions of the document, in its order */
   @BsonIgnore
   public List<String> sourceNames() {
      return List.copyOf(sources.keySet());
   }

   /**
    * @return The Microcks API each source description is linked to, by name, in the order of the document; the sources
    *         linked to none are left out
    */
   @BsonIgnore
   public Map<String, ServiceRef> links() {
      Map<String, ServiceRef> links = new LinkedHashMap<>();
      sources.forEach((sourceName, source) -> {
         if (source != null && source.service() != null) {
            links.put(sourceName, source.service());
         }
      });
      return links;
   }

   /**
    * @param sourceName The name of a source description of the document
    * @return The url of its contract resolved at the import, null when the document keeps none
    */
   public String urlOf(String sourceName) {
      WorkflowSource source = sources.get(sourceName);
      return source == null ? null : source.url();
   }

   /**
    * @param links The Microcks API each source description is linked to, by name; a name that is not a source of the
    *              document, and a null link, link nothing
    * @return The sources of the document with these links and the url they keep, in the order of the document
    */
   public LinkedHashMap<String, WorkflowSource> sourcesLinkedTo(Map<String, ServiceRef> links) {
      LinkedHashMap<String, WorkflowSource> linked = new LinkedHashMap<>();
      sources.forEach((sourceName, source) -> linked.put(sourceName,
            new WorkflowSource(source == null ? null : source.url(), links.get(sourceName))));
      return linked;
   }

   /**
    * @param urls The url of the contract of each source description, by name, resolved at the import; a name that is
    *             not a source of the document links nothing
    * @return The sources of the document with these urls and the links they keep, in the order of the document
    */
   public LinkedHashMap<String, WorkflowSource> sourcesReadAt(Map<String, String> urls) {
      LinkedHashMap<String, WorkflowSource> read = new LinkedHashMap<>();
      sources.forEach((sourceName, source) -> read.put(sourceName,
            new WorkflowSource(urls.get(sourceName), source == null ? null : source.service())));
      return read;
   }
}
