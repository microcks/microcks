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
package io.microcks.artifact.arazzo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads workflow artifacts from their YAML or JSON content.
 * @author SebastienDegodez
 */
public final class ArazzoArtifactReader {

   private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

   private ArazzoArtifactReader() {
   }

   /**
    * Parse a workflow artifact content.
    * @param content The artifact content as YAML or JSON
    * @return The parsed artifact
    * @throws ArazzoArtifactReadException if the content cannot be parsed
    */
   public static JsonNode parse(String content) throws ArazzoArtifactReadException {
      try {
         return YAML.readTree(content);
      } catch (JsonProcessingException jpe) {
         throw new ArazzoArtifactReadException("Workflow artifact cannot be parsed as YAML or JSON", jpe);
      }
   }

   /**
    * Parse a workflow artifact content.
    * @param content The artifact content as YAML or JSON
    * @return The parsed artifact, or a missing node when it cannot be parsed
    */
   public static JsonNode parseOrMissing(String content) {
      try {
         return YAML.readTree(content);
      } catch (JsonProcessingException jpe) {
         return MissingNode.getInstance();
      }
   }

   /**
    * Tell whether an artifact content has this root kind.
    * @param content The artifact content as YAML or JSON
    * @param kind    The expected kind value
    * @return Whether the artifact has this root kind
    */
   public static boolean isOfKind(String content, String kind) {
      try {
         return kind.equals(parse(content).path("kind").asText());
      } catch (ArazzoArtifactReadException e) {
         return false;
      }
   }

   /**
    * @param artifact A parsed workflow artifact
    * @param field    A metadata field name
    * @return The field value, empty when absent
    */
   public static String metadata(JsonNode artifact, String field) {
      return artifact.path("metadata").path(field).asText();
   }

   /**
    * @param artifact A parsed WorkflowMetadata
    * @return The API reference each source description is linked to
    */
   public static Map<String, ArazzoApiReference> sourceReferences(JsonNode artifact) {
      Map<String, ArazzoApiReference> references = new LinkedHashMap<>();
      for (Map.Entry<String, JsonNode> source : artifact.path("sources").properties()) {
         references.put(source.getKey(), new ArazzoApiReference(source.getValue().path("name").asText(),
               source.getValue().path("version").asText()));
      }
      return references;
   }

   /**
    * @param artifact A parsed WorkflowExamples
    * @return The workflow examples section
    */
   public static JsonNode workflowExamples(JsonNode artifact) {
      return artifact.path("workflows");
   }
}
